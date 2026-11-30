package com.suu.joydeck;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.locks.LockSupport;

/** Sends pointer and system commands over an authenticated loopback connection. */
class GlobalMouse {
    static final int PORT=37630;
    private static final int MAX_POINTER_DELTA=8192;
    enum State { OFF, STARTING, READY, FAILED }
    enum Failure { NONE, CREDENTIAL, CONNECT, HANDSHAKE, DISCONNECTED, QUEUE_FULL }
    private enum Kind { POINTER, RELEASE, KEY, CENTER_POINTER, WHEEL, APP_LIST, TAP, CENTER_VIEW, RECENTS, QUICK_SETTINGS }

    /** Commands are queued on the service looper; only the socket worker writes bytes. */
    private static final class Command {
        final Kind kind;
        final int x,y,buttons;
        Command(Kind kind,int x,int y,int buttons) {
            this.kind=kind;this.x=x;this.y=y;this.buttons=buttons;
        }
        Command(Kind kind,int value) { this(kind,value,0,0); }
    }

    static final class Wire {
        static final int HEARTBEAT=0, POINTER=1, KEY=2, WHEEL=3, APP_LIST=4, CENTER_VIEW=5, RECENTS=6;
        static final int QUICK_SETTINGS=7;
        static final int HELLO=0x46, ACK=0x41;
    }

    private volatile Session session;
    private volatile Failure configurationFailure=Failure.NONE;
    // The service looper applies these settings to each report before it enters the socket queue.
    private int mode=JoyInput.OPTICAL;
    private float gain=HomeMouseSettings.OPTICAL_DEFAULT/100f;
    private boolean positiveX=true;
    void configure(String token) {
        Session current=session;
        if(current!=null&&current.state!=State.FAILED&&current.token.equals(token))return;
        close();
        if(token==null || !token.matches("[0-9a-fA-F]{32}")) {configurationFailure=Failure.CREDENTIAL;return;}
        Session s=new Session(token);session=s;
        Thread t=new Thread(s,"JoyDeck local mouse"); t.setDaemon(true); t.start();
    }
    void tune(int mode,float gain,boolean positiveX) {
        this.mode=mode;this.gain=limit(gain);this.positiveX=positiveX;
    }
    private volatile boolean invertY,swapButtons;
    private volatile int smooth;
    void rearm(){Session s=session;if(s!=null)s.resetInput();}
    void options(boolean y,boolean swap,int level) {
        if(swapButtons!=swap)rearm();
        invertY=y;swapButtons=swap;smooth=Math.max(0,Math.min(3,level));
    }
    State outputState() {Session s=session;if(s!=null)return s.state;return configurationFailure==Failure.NONE?State.OFF:State.FAILED;}
    Failure failure(){Session s=session;return s==null?configurationFailure:s.failure;}
    private static float limit(float g){return Float.isFinite(g)?Math.max(.02f,Math.min(HomeMouseSettings.MAX_GYRO_GAIN,g)):.22f;}
    void report(int dx,int dy,int buttons){
        Session s=session;
        if(s==null || s.state!=State.READY)return;
        int b=buttons&3;
        if(swapButtons)b=((b&1)<<1)|((b&2)>>1);
        float x=dx*gain,y=dy*gain;
        // Keep the existing optical jump guard on a single report. Smoothing combines valid reports.
        if(mode==JoyInput.OPTICAL&&(int)Math.max(Math.abs(x),Math.abs(y))>MAX_POINTER_DELTA)
            x=y=0;
        s.offer(positiveX?x:-x,invertY?-y:y,b);
    }
    void tap(int buttons){
        Session s=session;
        if(s==null||s.state!=State.READY||!s.armed||s.centering)return;
        int b=buttons&3;
        if(swapButtons)b=((b&1)<<1)|((b&2)>>1);
        if(b!=0)s.enqueue(new Command(Kind.TAP,b));
    }
    boolean centerPointer(){
        Session s=session;return s!=null&&s.state==State.READY&&s.requestCenter();
    }
    void centerView(){
        Session s=session;
        if(s!=null&&s.state==State.READY)s.enqueue(new Command(Kind.CENTER_VIEW,0));
    }
    void openAppList(){
        Session s=session;
        if(s!=null&&s.state==State.READY)s.enqueue(new Command(Kind.APP_LIST,0));
    }
    void openRecents(){
        Session s=session;
        if(s!=null&&s.state==State.READY)s.enqueue(new Command(Kind.RECENTS,0));
    }
    void openQuickSettings(){
        Session s=session;
        if(s!=null&&s.state==State.READY)
            s.enqueue(new Command(Kind.QUICK_SETTINGS,0));
    }
    void scroll(int step){
        Session s=session;
        if(s!=null&&s.state==State.READY&&!s.centering&&(step==-1||step==1))s.enqueue(new Command(Kind.WHEEL,step));
    }
    void key(int key){
        Session s=session;
        if(s!=null&&s.state==State.READY&&key>=2&&key<=5)s.enqueue(new Command(Kind.KEY,key));
    }
    void close(){
        Session s=session; configurationFailure=Failure.NONE; session=null; if(s!=null)s.stop();
    }
    private final class Session implements Runnable {
        final String token; volatile State state=State.STARTING;
        volatile Failure failure=Failure.NONE;
        final ArrayBlockingQueue<Command> queue=new ArrayBlockingQueue<>(64);
        volatile Socket socket; volatile boolean stopped; private int prev=-1;
        private volatile boolean armed,centering;
        private volatile int inputGeneration;
        private float carryX,carryY;
        private final MouseMotion motion=new MouseMotion();
        private int sentButtons=-1;
        private final byte[] pointerFrame=new byte[6], actionFrame=new byte[2];
        private void send(DataOutputStream out,int x,int y,int b) throws IOException {
            long distance=Math.max(Math.abs((long)x),Math.abs((long)y));
            int frames=(int)((distance+MAX_POINTER_DELTA-1)/MAX_POINTER_DELTA);
            for(;frames>1;frames--){
                int frameX=x/frames,frameY=y/frames;
                sendPointerFrame(out,frameX,frameY,b);
                x-=frameX;y-=frameY;
            }
            sendPointerFrame(out,x,y,b);
        }
        private void sendPointerFrame(DataOutputStream out,int x,int y,int b) throws IOException {
            if(x==0&&y==0&&b==sentButtons)return;
            pointerFrame[0]=Wire.POINTER;pointerFrame[1]=(byte)(x>>>8);pointerFrame[2]=(byte)x;
            pointerFrame[3]=(byte)(y>>>8);pointerFrame[4]=(byte)y;pointerFrame[5]=(byte)b;
            out.write(pointerFrame);
            sentButtons=b;
        }
        Session(String token){this.token=token;}
        synchronized void resetInput(){
            carryX=carryY=0;
            inputGeneration++;centering=false;queue.clear();queue.offer(new Command(Kind.RELEASE,0));prev=-1;armed=false;
        }
        synchronized boolean requestCenter(){
            if(centering||prev>0)return false;
            carryX=carryY=0;
            centering=true;enqueue(new Command(Kind.CENTER_POINTER,inputGeneration));return !stopped;
        }
        private synchronized void finishCenter(int generation){
            if(generation!=inputGeneration)return;
            armed=false;prev=-1;centering=false;
        }
        private void sendCenter(DataOutputStream out,int generation) throws IOException {
            try{
                if(sentButtons>0||generation!=inputGeneration)return;
                while(motion.pending())motion.take();
                long deadline=System.nanoTime()+CenterGesture.TIMEOUT_NANOS;
                for(int i=0;i<CenterGesture.FRAMES&&!stopped&&generation==inputGeneration;i++){
                    if(System.nanoTime()>=deadline)break;
                    send(out,CenterGesture.dx(i),0,0);
                    if(i+1<CenterGesture.FRAMES){
                        long until=System.nanoTime()+CenterGesture.GAP_NANOS, remaining;
                        while(!stopped&&generation==inputGeneration&&(remaining=until-System.nanoTime())>0)
                            LockSupport.parkNanos(remaining);
                    }
                }
            }finally{finishCenter(generation);}
        }
        synchronized void offer(float dx,float dy,int b){
            if(centering)return;
            if(!armed){if(b!=0)return;armed=true;}
            carryX+=dx;carryY+=dy;
            int x=(int)carryX,y=(int)carryY;
            carryX-=x;carryY-=y;
            if(x==0 && y==0 && b==prev)return;
            prev=b;
            enqueue(new Command(Kind.POINTER,x,y,b));
        }
        void enqueue(Command r){if(!queue.offer(r)){fail(Failure.QUEUE_FULL);stop();}}
        private synchronized void fail(Failure cause){
            if(failure!=Failure.NONE)return;
            failure=cause;
            state=State.FAILED;
        }
        void stop(){
            stopped=true; Socket s=socket; if(s!=null)try{s.close();}catch(IOException ignored){}
        }
        @Override public void run(){
            Failure stage=Failure.CONNECT;
            try(Socket s=new Socket()){
                socket=s;
                if(stopped)return;
                s.connect(new InetSocketAddress("127.0.0.1",PORT),1300);
                stage=Failure.HANDSHAKE;
                s.setTcpNoDelay(true);s.setSoTimeout(1600);
                InputStream in=s.getInputStream(); DataOutputStream out=new DataOutputStream(s.getOutputStream());
                out.write(token.getBytes(StandardCharsets.US_ASCII));out.flush();
                if(in.read()!=Wire.HELLO)throw new IOException("Helper did not confirm the current protocol");
                stage=Failure.DISCONNECTED;
                state=State.READY;
                long next=0;
                while(!stopped){
                    long now=System.nanoTime();
                    if(motion.pending()&&now>=next){
                        int[] m=motion.take();
                        send(out,m[0],m[1],sentButtons);
                        next=now+6_000_000;
                    }
                    long wait=motion.pending()?Math.max(1,next-System.nanoTime()):500_000_000;
                    Command r=queue.poll(wait,java.util.concurrent.TimeUnit.NANOSECONDS);
                    if(r==null){
                        if(!motion.pending()){out.writeByte(Wire.HEARTBEAT);out.flush();if(in.read()!=Wire.ACK)throw new IOException("Helper stopped");}
                        continue;
                    }
                    switch(r.kind){
                        case TAP:
                            int held=Math.max(0,sentButtons);
                            if((held|r.x)!=held){send(out,0,0,held|r.x);send(out,0,0,held);}
                            break;
                        case APP_LIST: out.writeByte(Wire.APP_LIST);break;
                        case CENTER_VIEW: out.writeByte(Wire.CENTER_VIEW);break;
                        case RECENTS: out.writeByte(Wire.RECENTS);break;
                        case QUICK_SETTINGS: out.writeByte(Wire.QUICK_SETTINGS);break;
                        case WHEEL:
                        case KEY:
                            actionFrame[0]=(byte)(r.kind==Kind.WHEEL?Wire.WHEEL:Wire.KEY);
                            actionFrame[1]=(byte)r.x;
                            out.write(actionFrame);break;
                        case CENTER_POINTER: sendCenter(out,r.x);break;
                        case RELEASE:
                            while(motion.pending())motion.take();
                            send(out,0,0,0);break;
                        case POINTER:
                            if(smooth==0&&!motion.pending())send(out,r.x,r.y,r.buttons);
                            else {
                                // Changes to held buttons never wait for smoothing.
                                send(out,0,0,r.buttons);
                                if(!motion.pending())next=System.nanoTime();
                                motion.add(r.x,r.y,smooth+1);
                            }
                            break;
                    }
                }
            }catch(IOException ignored){}catch(InterruptedException e){Thread.currentThread().interrupt();}
            finally {if(!stopped)fail(stage);socket=null;}
        }
    }
}
