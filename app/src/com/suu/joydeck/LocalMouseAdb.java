package com.suu.joydeck;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.SystemClock;
import io.github.muntashirakon.adb.AbsAdbConnectionManager;
import io.github.muntashirakon.adb.AdbStream;
import java.util.function.BooleanSupplier;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

final class LocalMouseAdb extends AbsAdbConnectionManager {
    static final class HelperNotReadyException extends IOException {
        HelperNotReadyException(IOException cause){super(cause);}
    }
    private static final String LOOPBACK="127.0.0.1";

    // The shell resolves this app's packaged helper for the originating Android user.
    private static final String START_HELPER=
        "set -eu; umask 077; " +
        "apk=$(/system/bin/pm path --user \"$user\" jp.suu.joydeck | /system/bin/grep '^package:/data/app/.*/base\\.apk$'); " +
        "apk=${apk#package:}; [ -f \"$apk\" ] || exit 1; " +
        "file=$(/system/bin/mktemp /data/local/tmp/joydeck-pack.XXXXXXXX); " +
        "trap '/system/bin/rm -f \"$file\"' EXIT; " +
        "/system/bin/unzip -p \"$apk\" assets/joydeck-mouse-arm64 >\"$file\"; " +
        "/system/bin/unzip -p \"$apk\" assets/start-mouse-helper.sh | /system/bin/sh -s -- \"$file\" ";

    private final KeyStore.PrivateKeyEntry identity;

    LocalMouseAdb(Context context) throws Exception {
        identity=LocalAdbIdentity.load(context);
        setApi(Build.VERSION.SDK_INT);
        setTimeout(6,TimeUnit.SECONDS);
        setThrowOnUnauthorised(true);
    }

    @Override protected PrivateKey getPrivateKey(){return identity.getPrivateKey();}
    @Override protected Certificate getCertificate(){return identity.getCertificate();}
    @Override protected String getDeviceName(){return "JoyDeck";}

    boolean pairLocal(int port,String code) throws Exception {
        return pair(LOOPBACK,port,code);
    }

    boolean grantBootDebuggingPermission(int port,String packageName,BooleanSupplier stillRequested) throws Exception {
        if(!packageName.matches("[a-zA-Z0-9_.]+"))throw new IllegalArgumentException("Invalid application ID");
        try {
            if(!connect(LOOPBACK,port))throw new IOException("Local ADB connection timed out");
            if(!stillRequested.getAsBoolean())return false;
            // Use the already-paired shell only for the fixed permission on this app.
            String command="/system/bin/timeout 5 /system/bin/pm grant "+packageName
                +" android.permission.WRITE_SECURE_SETTINGS && echo JOYDECK_PERMISSION_GRANTED";
            try(AdbStream stream=openStream("shell:"+command)){
                BufferedReader output=new BufferedReader(new InputStreamReader(stream.openInputStream(),StandardCharsets.UTF_8));
                for(int i=0;i<8;i++){
                    String line=output.readLine();
                    if(line==null)break;
                    if("JOYDECK_PERMISSION_GRANTED".equals(line))return true;
                }
                return false;
            }
        } finally {
            disconnect();
        }
    }

    LocalMouseRecoveryHandoff.Outcome startHelper(int port,String token,BooleanSupplier stillEnabled) throws Exception {
        if(!token.matches("[0-9a-f]{32}"))throw new IllegalArgumentException("Invalid helper token");
        try {
            if(!connect(LOOPBACK,port))throw new IOException("Local ADB connection timed out");
            if(!stillEnabled.getAsBoolean())return LocalMouseRecoveryHandoff.Outcome.CANCELLED;
            int uid=android.os.Process.myUid();
            // Android allocates 100000 UIDs per user. The launcher verifies the candidate with pm.
            String command="user="+(uid/100000)+"; "+START_HELPER+token+" \"$user\" "+uid;
            try(AdbStream stream=openStream("shell:"+command)){
                BufferedReader output=new BufferedReader(new InputStreamReader(stream.openInputStream(),StandardCharsets.UTF_8));
                for(int i=0;i<8;i++){
                    String line=output.readLine();
                    if(line==null)break;
                    if(line.matches("JOYDECK_HELPER_READY [1-9][0-9]*"))return LocalMouseRecoveryHandoff.Outcome.READY;
                    if(line.equals("JOYDECK_CREDENTIAL_SAVE_FAILED"))return LocalMouseRecoveryHandoff.Outcome.CREDENTIAL_SAVE_FAILED;
                }
            } catch(IOException failure){
                throw new HelperNotReadyException(failure);
            }
            throw new HelperNotReadyException(null);
        } finally {
            try{disconnect();}catch(IOException ignored){
                // A cleanup error cannot change the receiver's decision or the original launch error.
            }
        }
    }

    static Set<InetAddress> wifiAddresses(Context context){
        ConnectivityManager networks=context.getSystemService(ConnectivityManager.class);
        if(networks==null)return Collections.emptySet();
        Set<InetAddress> addresses=new HashSet<>();
        for(Network network:networks.getAllNetworks()){
            NetworkCapabilities capabilities=networks.getNetworkCapabilities(network);
            if(capabilities==null||!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))continue;
            LinkProperties link=networks.getLinkProperties(network);
            if(link!=null)for(LinkAddress address:link.getLinkAddresses())addresses.add(address.getAddress());
        }
        return addresses;
    }

    static int discover(Context context,boolean pairing,Set<InetAddress> addresses,long timeout) throws InterruptedException {
        NsdManager nsd=context.getSystemService(NsdManager.class);
        if(nsd==null||addresses.isEmpty())return -1;
        String type=pairing?"_adb-tls-pairing._tcp.":"_adb-tls-connect._tcp.";
        ArrayBlockingQueue<NsdServiceInfo> services=new ArrayBlockingQueue<>(12);
        NsdManager.DiscoveryListener discovery=new NsdManager.DiscoveryListener(){
            @Override public void onDiscoveryStarted(String type){}
            @Override public void onDiscoveryStopped(String type){}
            @Override public void onStartDiscoveryFailed(String type,int error){services.offer(new NsdServiceInfo());}
            @Override public void onStopDiscoveryFailed(String type,int error){}
            @Override public void onServiceFound(NsdServiceInfo info){services.offer(info);}
            @Override public void onServiceLost(NsdServiceInfo info){}
        };
        long deadline=SystemClock.elapsedRealtime()+timeout;
        nsd.discoverServices(type,NsdManager.PROTOCOL_DNS_SD,discovery);
        try {
            while(SystemClock.elapsedRealtime()<deadline){
                NsdServiceInfo info=services.poll(Math.max(1,deadline-SystemClock.elapsedRealtime()),TimeUnit.MILLISECONDS);
                if(info==null||info.getServiceName()==null)return -1;
                CountDownLatch complete=new CountDownLatch(1);
                AtomicInteger port=new AtomicInteger(-1);
                nsd.resolveService(info,new NsdManager.ResolveListener(){
                    @Override public void onResolveFailed(NsdServiceInfo info,int error){complete.countDown();}
                    @Override public void onServiceResolved(NsdServiceInfo resolved){
                        for(InetAddress host:resolved.getHostAddresses()){
                            if(addresses.contains(host)){port.set(resolved.getPort());break;}
                        }
                        complete.countDown();
                    }
                });
                if(complete.await(Math.max(1,deadline-SystemClock.elapsedRealtime()),TimeUnit.MILLISECONDS)&&port.get()>0)return port.get();
            }
            return -1;
        } finally {
            try{nsd.stopServiceDiscovery(discovery);}catch(IllegalArgumentException ignored){}
        }
    }
}
