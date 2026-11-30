package com.suu.joydeck;

import static com.suu.joydeck.ConnectionStarts.Delivery.*;

public final class ConnectionStartsTest {
    private static int assertions;
    private static void check(boolean condition,String description){
        if(!condition)throw new AssertionError(description);
        assertions++;
    }

    public static void main(String[] args){
        ConnectionStarts starts=new ConnectionStarts();
        int[] promotions={0};
        Runnable promote=()->promotions[0]++;

        long pairing=starts.request();
        check(pairing!=0&&starts.request()==0,"one start can wait for service delivery");
        check(!starts.cancel(),"disconnect while waiting defers service teardown");
        check(!starts.cancel(),"repeated disconnect still defers teardown");
        check(starts.deliver(pairing,0,promote)==STOP&&promotions[0]==1,"cancelled start promotes before it stops");
        check(!starts.hasRequest(),"cancelled start has no remaining work");

        long old=starts.request();
        starts.cancel();
        long reconnect=starts.request();
        check(reconnect!=0&&reconnect!=old,"immediate reconnect gets a new generation");
        check(starts.deliver(old,0,promote)==STOP&&promotions[0]==2,"old delivery still acknowledges the FGS start");
        check(starts.hasRequest()&&!starts.finish(old),"old delivery or destruction cannot remove the pending reconnect");
        check(starts.deliver(reconnect,0,promote)==START_BLE&&promotions[0]==3,"reconnect promotes and starts BLE once");
        check(starts.deliver(reconnect,reconnect,promote)==KEEP_RUNNING&&promotions[0]==3,
            "duplicate delivery preserves the active notification and connection");
        check(starts.deliver(old,reconnect,promote)==KEEP_RUNNING&&promotions[0]==3,
            "a stale intent cannot replace the active notification or its disconnect action");
        check(starts.deliver(old,0,promote)==STOP&&promotions[0]==4,
            "an unpromoted instance still acknowledges a stale delivery while another owns the session");
        check(!starts.isCurrent(old)&&starts.isCurrent(reconnect),"only the current notification can disconnect");
        check(starts.request()==0,"an active connection rejects duplicate starts");
        check(starts.cancel(),"disconnect may stop the active foreground service");

        long next=starts.request();
        check(!starts.finish(reconnect)&&starts.isCurrent(next),"old service destruction preserves the next request");
        try{
            starts.deliver(next,0,()->{throw new SecurityException("Bluetooth permission revoked");});
            throw new AssertionError("promotion exception was lost");
        }catch(SecurityException expected){
            check(starts.finish(next),"promotion failure releases the current request");
        }
        long retry=starts.request();
        check(retry!=0&&starts.deliver(retry,0,promote)==START_BLE,"a user can retry after permission recovery");
        check(starts.finish(retry)&&!starts.hasRequest(),"destroying the active service releases it");

        ConnectionStarts restarted=new ConnectionStarts();
        check(restarted.deliver(retry,0,promote)==STOP&&!restarted.hasRequest(),"process restart acknowledges an unowned start without opening BLE");
        System.out.println(assertions+" foreground service start assertions passed");
    }
}
