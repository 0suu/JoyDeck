package com.suu.joydeck;

import android.content.Context;
import android.content.res.Resources;
import java.util.Locale;

/** Home UI defaults to the device language, with only Japanese and English supported. */
final class UiLanguage {
    private UiLanguage(){}
    static int selection(Context context){
        int saved=context.getSharedPreferences(HomeMouseSettings.FILE,Context.MODE_PRIVATE).getInt(HomeMouseSettings.LANGUAGE,0);
        return saved==1||saved==2?saved:0;
    }
    static boolean japanese(Context context){
        int choice=selection(context);
        if(choice!=0)return choice==1;
        Locale system=Resources.getSystem().getConfiguration().getLocales().get(0);
        return system!=null&&"ja".equals(system.getLanguage());
    }
    static String text(Context context,String ja,String en){return japanese(context)?ja:en;}
    static String holdSync(Context context){
        return text(context,"Joy-ConのSYNCボタンを長押ししてください。","Hold the SYNC button on your Joy-Con.");
    }
}
