package com.suu.joydeck;

/** Joy-Con 2 BLE feedback reports and player LEDs. */
final class JoyHaptics {
    static final long FRAME_MS=24, SHORT_PULSE_MS=72, LONG_PULSE_MS=240, SETTLE_MS=65;
    // Frequencies and packed layout: linux-switch2 PROTOCOL.md, section 44.
    // Fixed conservative amplitudes; well below the driver's 450-unit cap.
    private static final int HF=0x187,LF=0x112,HIGH=110,LOW=70;
    static byte[] frame(int sequence,boolean vibrate){
        int h=vibrate?HIGH:0,l=vibrate?LOW:0;
        byte[] report=new byte[17];
        report[1]=(byte)(0x50|(sequence&15));
        for(int i=2;i<report.length;i+=5){
            report[i]=(byte)HF;
            report[i+1]=(byte)((HF>>>8)|(h<<2));
            report[i+2]=(byte)((h>>>6)|(LF<<4));
            report[i+3]=(byte)((LF>>>4)|(l<<6));
            report[i+4]=(byte)(l>>>2);
        }
        return report;
    }
    // Console player masks; low nibble selects solid LEDs.
    private static final int[] PLAYER_LED_MASKS={1,3,7,15,9,5,13,6};
    static byte[] playerLeds(int player){
        if(player<1||player>PLAYER_LED_MASKS.length)throw new IllegalArgumentException("player");
        return ledCommand(7,PLAYER_LED_MASKS[player-1]);
    }
    static byte[] disableLedFlashing(){return ledCommand(8,0);}
    private static byte[] ledCommand(int sub,int value){
        return new byte[]{9,(byte)0x91,1,(byte)sub,0,8,0,0,(byte)value,0,0,0,0,0,0,0};
    }
    private JoyHaptics(){}
}
