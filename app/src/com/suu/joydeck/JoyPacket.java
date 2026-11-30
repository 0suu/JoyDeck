package com.suu.joydeck;

final class JoyPacket {
    static final int LEFT=0x2067, RIGHT=0x2066;
    static final int CONTACT_DISTANCE=800, LIFT_DISTANCE=1400;
    final int sequence, bindButtons, x, y, distance, stickX, stickY, gyroX, gyroY, gyroZ;
    private JoyPacket(byte[] b, int model) {
        sequence=u(b,0) | u(b,1)<<8 | u(b,2)<<16;
        int raw=u(b,3) | u(b,4)<<8 | u(b,5)<<16 | u(b,6)<<24;
        bindButtons=ButtonBindings.fromRaw(raw,model==LEFT);
        x=s16(b,16); y=s16(b,18); distance=s16(b,22);
        int i=model==LEFT?10:13;
        stickX=u(b,i)|(u(b,i+1)&15)<<8;
        stickY=(u(b,i+1)>>4)|u(b,i+2)<<4;
        gyroX=s16(b,54); gyroY=s16(b,56); gyroZ=s16(b,58);
    }
    static int advertisedModel(byte[] m) {
        if(m==null || m.length<16) return 0;
        int model=u(m,5)|u(m,6)<<8;
        if(model!=LEFT&&model!=RIGHT)return 0;
        for(int i=10;i<16;i++) if(m[i]!=0) return 0; // only accept controller in SYNC mode
        return model;
    }
    static JoyPacket parse(byte[] b, int model) {
        return b!=null && b.length==63 && (model==LEFT||model==RIGHT) ? new JoyPacket(b,model) : null;
    }
    static int delta(int now,int prev) {return (short)(now-prev);}
    static int u(byte[] b,int i) {return b[i]&255;}
    static int s16(byte[] b,int i) {return (short)(u(b,i)|(u(b,i+1)<<8));}
    static final class Surface {
        boolean contact, hadContact;
        int dx, dy;
        JoyPacket previous;
        boolean accept(JoyPacket p) {
            if(previous!=null && p.sequence==previous.sequence) return false;
            dx=dy=0;
            hadContact=contact;
            contact=p.distance>0 && p.distance<(contact?LIFT_DISTANCE:CONTACT_DISTANCE);
            if (contact && hadContact && previous!=null) { dx=delta(p.x,previous.x); dy=delta(p.y,previous.y); }
            previous=p;
            return true;
        }
        void reset() {contact=hadContact=false; previous=null; dx=dy=0;}
    }
}
