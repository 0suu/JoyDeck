package com.suu.joydeck;

import java.util.regex.Pattern;

/** One previously validated controller. Never match by name or by left/right alone. */
final class RememberedJoyCon {
    static final int UNKNOWN=-1, PUBLIC=0, RANDOM=1;
    private static final Pattern ADDRESS=Pattern.compile("(?:[0-9A-F]{2}:){5}[0-9A-F]{2}");
    final String address;
    final int variant,addressType;

    private RememberedJoyCon(String address,int variant,int addressType){
        this.address=address;this.variant=variant;this.addressType=addressType;
    }
    static RememberedJoyCon of(String address,int variant,int addressType){
        if(address==null||!ADDRESS.matcher(address).matches()||"00:00:00:00:00:00".equals(address)||
           (variant!=JoyPacket.LEFT&&variant!=JoyPacket.RIGHT))return null;
        int type=addressType==PUBLIC||addressType==RANDOM?addressType:UNKNOWN;
        return new RememberedJoyCon(address,variant,type);
    }
    static RememberedJoyCon parse(String saved){
        if(saved==null||saved.length()>40)return null;
        String[] fields=saved.split("/",-1);
        if(fields.length!=3)return null;
        try{return of(fields[0],Integer.parseInt(fields[1]),Integer.parseInt(fields[2]));}
        catch(NumberFormatException e){return null;}
    }
    String encode(){return address+"/"+variant+"/"+addressType;}
    boolean matches(String address,int variant){return this.variant==variant&&this.address.equals(address);}
}
