package com.vibe.tvlauncher.preview;
import android.app.Activity;
import android.content.Intent;
    public final class HomeEntry extends Activity {
        @Override protected void onCreate(android.os.Bundle state){
            super.onCreate(state);
            android.util.Log.i("VibeNav","home-entry");
            Intent go=new Intent(this,MainActivity.class).setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_NO_ANIMATION);
            startActivity(go);
            finish();
        }
    }
