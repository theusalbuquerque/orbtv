package com.vibe.tvlauncher.preview;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.os.Build;
import android.provider.Settings;
import android.net.Uri;
import java.io.*;
import java.net.*;
import java.util.*;
import org.json.*;

public final class VibeUpdater {
    static final long INTERVAL=6L*60*60*1000;
    static HttpURLConnection connect(String url) throws Exception {
        if(!url.startsWith("https://"))throw new IOException("HTTPS obrigatório");
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        c.setConnectTimeout(15000);c.setReadTimeout(30000);c.setRequestProperty("User-Agent","OrbTV-Updater");return c;
    }
    static long version(PackageInfo p){return Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;}
    static Signature[] signatures(PackageInfo p){return Build.VERSION.SDK_INT>=28?p.signingInfo.getApkContentsSigners():p.signatures;}
    static File fetch(Context ctx,String repo) throws Exception {
        if(!repo.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))throw new IOException("Configure o repositório GitHub");
        HttpURLConnection c=connect("https://api.github.com/repos/"+repo+"/releases?per_page=20");
        JSONArray releases;
        int status=c.getResponseCode();if(status==404){c.disconnect();throw new IOException("Repositório privado, inexistente ou sem acesso público às releases");}
        try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){out.write(b,0,n);if(out.size()>4000000)throw new IOException("Resposta muito grande");}releases=new JSONArray(out.toString("UTF-8"));
        }finally{c.disconnect();}
        PackageManager pm=ctx.getPackageManager();int flags=Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;
        PackageInfo current=pm.getPackageInfo(ctx.getPackageName(),flags);
        for(int i=0;i<releases.length();i++){
            JSONObject r=releases.getJSONObject(i);if(r.optBoolean("draft"))continue;JSONArray assets=r.optJSONArray("assets");if(assets==null)continue;
            for(int j=0;j<assets.length();j++){
                JSONObject a=assets.getJSONObject(j);String name=a.optString("name");if(!name.toLowerCase(Locale.ROOT).endsWith(".apk"))continue;
                java.util.regex.Matcher m=java.util.regex.Pattern.compile("(?i)beta[.-]?(\\d+)").matcher(name);if(m.find()&&Integer.parseInt(m.group(1))+1<=version(current))continue;
                String url=a.optString("browser_download_url");if(!url.startsWith("https://github.com/"+repo+"/releases/download/"))continue;
                File f=new File(ctx.getCacheDir(),"vibe-update.apk");HttpURLConnection d=connect(url);
                try(InputStream in=d.getInputStream();OutputStream out=new FileOutputStream(f)){byte[] b=new byte[32768];int n;long total=0;while((n=in.read(b))!=-1){total+=n;if(total>200L*1024*1024)throw new IOException("APK muito grande");out.write(b,0,n);}}finally{d.disconnect();}
                PackageInfo next=pm.getPackageArchiveInfo(f.getAbsolutePath(),flags);
                if(next!=null&&ctx.getPackageName().equals(next.packageName)&&version(next)>version(current)&&new HashSet<>(Arrays.asList(signatures(current))).equals(new HashSet<>(Arrays.asList(signatures(next)))))return f;
                f.delete();
            }
        }return null;
    }
    static void install(Context ctx,File f) throws Exception {
        PackageInstaller pi=ctx.getPackageManager().getPackageInstaller();PackageInstaller.SessionParams p=new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);p.setAppPackageName(ctx.getPackageName());
        if(Build.VERSION.SDK_INT>=31)p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id=pi.createSession(p);
        try(PackageInstaller.Session s=pi.openSession(id)){
            try(InputStream in=new FileInputStream(f);OutputStream out=s.openWrite("base.apk",0,f.length())){byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1)out.write(b,0,n);s.fsync(out);}
            Intent callback=new Intent(ctx,Result.class);PendingIntent pending=PendingIntent.getBroadcast(ctx,id,callback,PendingIntent.FLAG_UPDATE_CURRENT|(Build.VERSION.SDK_INT>=31?PendingIntent.FLAG_MUTABLE:0));s.commit(pending.getIntentSender());
        }catch(Exception e){pi.abandonSession(id);throw e;}
    }
    public static class Result extends BroadcastReceiver {
        @Override public void onReceive(Context c,Intent i){int status=i.getIntExtra(PackageInstaller.EXTRA_STATUS,PackageInstaller.STATUS_FAILURE);if(status==PackageInstaller.STATUS_PENDING_USER_ACTION){Intent confirm=i.getParcelableExtra(Intent.EXTRA_INTENT);if(confirm!=null){confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);try{c.startActivity(confirm);}catch(Exception ignored){}}}else if(status!=PackageInstaller.STATUS_SUCCESS)android.widget.Toast.makeText(c,"Falha na instalação da atualização",android.widget.Toast.LENGTH_LONG).show();}
    }
}
