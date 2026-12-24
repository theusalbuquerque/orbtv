package com.vibe.tvlauncher.preview;

import com.vibe.tvlauncher.preview.VideoFeed.Clip;
import android.app.*;
import android.accounts.*;
import android.database.Cursor;
import android.provider.CalendarContract;
import android.os.Build;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.media.MediaRouter;
import android.view.animation.DecelerateInterpolator;
import android.widget.*;
import android.net.Uri;
import android.provider.Settings;
import android.animation.ObjectAnimator;
import java.util.*;
import java.util.concurrent.*;
import java.text.*;
import java.net.*;
import java.io.*;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import java.nio.charset.StandardCharsets;
import org.json.*;

public class MainActivity extends Activity {
    SharedPreferences prefs;
    OrbClock clockSource;
    long orbNow(){return clockSource==null?System.currentTimeMillis():clockSource.now();}
    Calendar orbCalendar(){Calendar c=Calendar.getInstance();c.setTimeInMillis(orbNow());return c;}
    Date orbDate(){return new Date(orbNow());}
    final Locale pt=new Locale("pt","BR");
    final ExecutorService io=Executors.newFixedThreadPool(2);
    final ArrayList<View> tiles=new ArrayList<>();
    FrameLayout root, window;
    TextView clock,date,temp,details,place,searchButton,heading;
    FrameLayout weather;
    int w,h,row,ink,panel,accent,selected=0,generation;
    boolean night,loaded;
    long nextWeather,nextCatalogRefresh,lastAppScan;
    static final long CATALOG_TTL=12L*60*60*1000;
    ObjectAnimator scroll;
    static final int TOP=296, WIDGET_Y=298, GRID_Y=WIDGET_Y+82;
    int px(float n){return Math.round(n*h/540f);}
    void add(FrameLayout parent,View v,int x,int y,int width,int height){
        if(parent==window&&window!=null){
            for(int i=window.getChildCount()-1;i>=0;i--)if(window.getChildAt(i)!=v)window.removeViewAt(i);
            if(v.getParent()==window)return;
        }
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(width,height);
        lp.leftMargin=x; lp.topMargin=y;parent.addView(v,lp);
    }
    TextView label(float size,String s){
        TextView t=new TextView(this);
        t.setTextSize(0,px(size)); t.setSingleLine(true);t.setIncludeFontPadding(false);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setGravity(Gravity.CENTER_VERTICAL);t.setText(s);t.setTextColor(ink);
        return t;
    }
    static int lighterSurface(int color){
        return (color&0xffffff)|(Math.round((color>>>24)*.8f)<<24);
    }
    GradientDrawable box(int bg,int radius,boolean focus){
        GradientDrawable g=new GradientDrawable();g.setColor(bg);g.setCornerRadius(px(radius));
        if(focus)g.setStroke(px(3),accent);return g;
    }
    Bitmap frost,detailFrost;
    int heroSerial,detailSerial;
    static void blurPass(int[] src,int[] dst,int width,int height,int radius){
        int count=2*radius+1;
        for(int y=0;y<height;y++){
            int r=0,g=0,b=0;
            for(int x=-radius;x<width+radius;x++){
                int c=src[y*width+Math.max(0,Math.min(width-1,x))];
                r+=(c>>16)&255;g+=(c>>8)&255;b+=c&255;
                if(x<radius)continue;
                dst[(x-radius)*height+y]=0xff000000|(r/count<<16)|(g/count<<8)|b/count;
                c=src[y*width+Math.max(0,x-2*radius)];
                r-=(c>>16)&255;g-=(c>>8)&255;b-=c&255;
            }
        }
    }
    void prepareGlass(Bitmap source,boolean movie){
        int serial=movie?++detailSerial:++heroSerial;
        if(movie)detailFrost=null;else frost=null;
        refreshGlass(movie);
        if(source==null)return;
        heroPool.execute(()->{
            try{
                int x=240,y=Math.max(1,Math.round(x*h/(float)w));
                Bitmap small=Bitmap.createBitmap(x,y,Bitmap.Config.ARGB_8888);
                float z=Math.max(x/(float)source.getWidth(),y/(float)source.getHeight());
                Matrix m=new Matrix();m.setScale(z,z);m.postTranslate((x-source.getWidth()*z)/2,(y-source.getHeight()*z)/2);
                new Canvas(small).drawBitmap(source,m,new Paint(Paint.FILTER_BITMAP_FLAG));
                int[] a=new int[x*y],b=new int[x*y];small.getPixels(a,0,x,0,0,x,y);
                for(int i=0;i<3;i++){blurPass(a,b,x,y,5);blurPass(b,a,y,x,5);}
                small.setPixels(a,0,x,0,0,x,y);
                runOnUiThread(()->{
                    if(isDestroyed()||serial!=(movie?detailSerial:heroSerial))return;
                    if(movie)detailFrost=small;else frost=small;
                    refreshGlass(movie);
                });
            }catch(RuntimeException e){android.util.Log.w("VibeGlass",e.getClass().getSimpleName());}
        });
    }
    void refreshGlass(boolean movie){
        if(movie){if(infoPanel!=null)refreshButtons(infoPanel);return;}
        for(View v:new View[]{bar,weather,agenda,ramCard,profile,searchButton})if(v!=null)v.invalidate();
    }
    void refreshButtons(View v){
        if(v.getBackground() instanceof SurfaceGlass)v.invalidate();
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++)refreshButtons(g.getChildAt(i));
        }
    }
    class SurfaceGlass extends Drawable{
        final View host;final int radius;final boolean movie;boolean focus,page;
        final Paint paint=new Paint(3);final RectF rect=new RectF();
        final int[] pos=new int[2],origin=new int[2];
        final Matrix matrix=new Matrix();
        Bitmap cached;BitmapShader shader;Shader sheen,rim;
        SurfaceGlass(View v,int r,boolean f,boolean d){host=v;radius=px(r);focus=f;movie=d;}
        @Override protected void onBoundsChange(Rect b){
            if(b.isEmpty()||host==null)return;
            sheen=new LinearGradient(0,0,0,b.height(),new int[]{0x50ffffff,0x09ffffff,0x00000000,0x19001228},new float[]{0,.23f,.7f,1},Shader.TileMode.CLAMP);
            rim=new LinearGradient(0,0,b.width()*.12f,b.height(),new int[]{0xe0ffffff,0x47ffffff,0x31132438,0x87ffffff},null,Shader.TileMode.CLAMP);
        }
        public void getOutline(Outline o){o.setRoundRect(getBounds(),radius);o.setAlpha(.36f);}
        public void draw(Canvas c){
            rect.set(getBounds());float r=Math.min(radius,Math.min(rect.width(),rect.height())/2);
            if(host!=null){
                Bitmap bmp=page?null:movie?detailFrost:(mode==0?frost:null);
                paint.setStyle(Paint.Style.FILL);paint.setColor(Color.WHITE);
                if(bmp!=null){
                    if(cached!=bmp){cached=bmp;shader=new BitmapShader(bmp,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);}
                    host.getLocationInWindow(pos);root.getLocationInWindow(origin);
                    float k=1.035f;
                    matrix.setScale(w*k/bmp.getWidth(),h*k/bmp.getHeight());
                    matrix.postTranslate((origin[0]-pos[0])*k+rect.centerX()*(1-k),(origin[1]-pos[1])*k+rect.centerY()*(1-k));
                    shader.setLocalMatrix(matrix);paint.setShader(shader);c.drawRoundRect(rect,r,r,paint);
                }
                paint.setShader(null);
                boolean neutral=mode!=0&&(host==weather||host==agenda);
                if(page){
                    boolean active=host.isActivated();
                    paint.setColor(active?(night?0xeff3f7ff:0xf01c3149):
                        focus?(night?0xc336495f:0xe8f6fbff):(night?0x97101b2b:0x98f6faff));
                }else paint.setColor(neutral?(night?0xff151820:0xfff2f4f8):movie?(focus?0xe6f7fbff:0xb9121a2b):(night?0xae0a101c:0xaff6faff));
                c.drawRoundRect(rect,r,r,paint);paint.setColor(Color.WHITE);paint.setShader(sheen);c.drawRoundRect(rect,r,r,paint);
            }
            float line=focus?Math.max(2,px(page?2.4f:3)):Math.max(1,px(.85f));
            rect.inset(line/2,line/2);r=Math.max(0,r-line/2);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(line);
            paint.setShader(focus?null:rim);paint.setColor(focus?accent:Color.WHITE);c.drawRoundRect(rect,r,r,paint);
            paint.setShader(null);
        }
        public int getOpacity(){return PixelFormat.TRANSLUCENT;}
        public void setAlpha(int alpha){}
        public void setColorFilter(ColorFilter filter){}
    }
    Drawable ring(int r,boolean on){return on?new SurfaceGlass(null,r,true,false):null;}
    void glass(View v,int r,boolean on,boolean movie){
        v.setBackground(new SurfaceGlass(v,r,on,movie));v.setElevation(px(2));
    }
    boolean dark(){
        int hour=orbCalendar().get(Calendar.HOUR_OF_DAY);
        int mode=prefs.getInt("theme",2);
        return mode==1 || (mode==2 && (hour>=18||hour<6));
    }
    @Override public void onCreate(android.os.Bundle b){
        super.onCreate(b);observeHome();
        if(Build.VERSION.SDK_INT>=33)BackApi.install(this);
        android.util.Log.i("VibeNav","create home="+getIntent().hasCategory(Intent.CATEGORY_HOME));
        prefs=getSharedPreferences("vibe",0);
        clockSource=new OrbClock(this,prefs,this::refreshClock);
        root=new FrameLayout(this);setContentView(root);
        io.execute(this::trimArt);
        root.post(()->{
            w=root.getWidth();h=root.getHeight();
            root.setFocusableInTouchMode(true);root.requestFocus();int margin=w/20;
            stage(margin);
            bar=new FrameLayout(this);
            add(root,bar,(w-px(282))/2,px(20),px(282),px(34));
            for(int i=0;i<3;i++){
                int j=i;
                TextView t=tabs[i]=label(12,names[i]);t.setGravity(Gravity.CENTER);
                add(bar,t,px(3+92*i),px(3),px(92),px(28));
                t.setFocusable(true);t.setOnFocusChangeListener((v,on)->styleTabs());
                t.setOnClickListener(v->{if(mode!=j){visitCatalog(j,true);}else if(mode!=0)enterShelf();else if(!cards.isEmpty())cards.get(0).requestFocus();else down();});
            }
            weather=new FrameLayout(this);
            add(root,weather,margin,px(WIDGET_Y),px(340),px(76));weather.setPivotX(0);weather.setPivotY(0);
            temp=label(24,"—");details=label(12,"Atualizando clima…");place=label(13,city());
            add(weather,temp,px(17),px(3),px(145),px(30));
            add(weather,details,px(18),px(50),px(145),px(20));
            add(weather,place,px(18),px(31),px(145),px(19));
            for(int i=0;i<6;i++){
                TextView t=hours[i]=label(14,"·");t.setSingleLine(false);t.setMaxLines(3);
                t.setGravity(Gravity.CENTER);t.setLineSpacing(px(4),1);
                add(weather,t,px(165+56*i),px(5),px(56),px(66));
            }
            searchButton=new Magnifier(this);searchButton.setContentDescription("Buscar filmes e séries");
            add(root,searchButton,w-margin-px(76),px(20),px(34),px(34));
            heading=label(14,"Aplicativos");
            dashboard(margin);

            row=px(105);
            bind(searchButton,-1);bind(weather,-2);
            searchButton.setOnClickListener(v->searchContent());weather.setOnClickListener(v->dashboardPage());
            paint();updateWidgets(true);root.setFocusable(false);tabs[0].requestFocus();
            showInitialHome();restoreHomeSurface();
            root.postOnAnimation(()->{
                if(isDestroyed())return;
                if(foreground){clockTick.run();tick.run();}apps();checkRemoteTest(getIntent());
            });
        });
    }

    ImageView backdrop,under;
    View sideShade,lowerShade,scrollShade;
    FrameLayout contentGrid,homeGrid;
    View wash;
    int sampled=0xff427fb2;
    String sampledUrl="";
    int tone(int rgb,float amount){
        int base=night?4:249;
        return Color.rgb(Math.round(base+(Color.red(rgb)-base)*amount),
            Math.round(base+(Color.green(rgb)-base)*amount),Math.round(base+(Color.blue(rgb)-base)*amount));
    }
    void colorWash(){
        if(active!=null&&!active.url.equals(sampledUrl)){
            Bitmap art=large.get(active.url);
            if(art==null&&backdrop.getDrawable() instanceof android.graphics.drawable.BitmapDrawable)
                art=((android.graphics.drawable.BitmapDrawable)backdrop.getDrawable()).getBitmap();
            if(art!=null&&!art.isRecycled()&&(Build.VERSION.SDK_INT<26||art.getConfig()!=Bitmap.Config.HARDWARE)){
                int[] bins=new int[24],red=new int[24],green=new int[24],blue=new int[24];
                float[] hsv=new float[3];int best=0;
                for(int y=1;y<12;y++)for(int x=1;x<18;x++){
                    int c=art.getPixel(art.getWidth()*x/18,art.getHeight()*y/12);
                    Color.colorToHSV(c,hsv);
                    if(hsv[2]<.13f||hsv[1]<.12f)continue;
                    int k=Math.min(23,(int)(hsv[0]/15));
                    int weight=1+(int)(hsv[1]*5);
                    bins[k]+=weight;red[k]+=Color.red(c)*weight;green[k]+=Color.green(c)*weight;blue[k]+=Color.blue(c)*weight;
                    if(bins[k]>bins[best])best=k;
                }
                int n=bins[best];
                sampled=n==0?0xff8394a5:Color.rgb(red[best]/n,green[best]/n,blue[best]/n);
                sampledUrl=active.url;
            }
        }
        int rgb=sampled&0xffffff;
        wash.setBackground(new GradientDrawable(GradientDrawable.Orientation.TR_BL,
            new int[]{tone(rgb,night?.42f:.34f),tone(rgb,night?.19f:.17f),tone(rgb,.055f)}));
    }
    TextView featured,byline;
    Pick active;
    String drawn="";
    
    void stage(int margin){
        under=new ImageView(this);backdrop=new ImageView(this);
        for(ImageView v:new ImageView[]{under,backdrop}){
            v.setScaleType(ImageView.ScaleType.CENTER_CROP);
            add(root,v,0,0,w,h);
        }
        sideShade=new View(this);lowerShade=new View(this);
        add(root,sideShade,0,0,w,h);add(root,lowerShade,0,0,w,h);
        scrollShade=new View(this);scrollShade.setAlpha(0f);add(root,scrollShade,0,px(TOP),w,h-px(TOP));
        wash=new View(this);wash.setAlpha(0f);add(root,wash,0,0,w,h);
        window=new FrameLayout(this){
            @Override protected void onScrollChanged(int x,int y,int oldX,int oldY){
                super.onScrollChanged(x,y,oldX,oldY);
                float t=Math.min(1f,Math.max(0,y/(float)px(190)));
                scrollShade.setAlpha(t);updateWidgets(false);if(weather!=null)weather.invalidate();if(agenda!=null)agenda.invalidate();
                }
        };
        window.setClipChildren(true);
        add(root,window,0,px(TOP),w,h-px(TOP)-px(16));
        byline=label(14,"");byline.setLetterSpacing(.015f);
        featured=label(32,"");featured.setSingleLine(false);featured.setMaxLines(2);
        featured.setGravity(Gravity.BOTTOM);featured.setTypeface(Typeface.create("sans-serif-medium",0));
        add(root,featured,margin,px(122),px(432),px(99));
        titleLogo=new ImageView(this);titleLogo.setScaleType(ImageView.ScaleType.FIT_START);
        titleLogo.setContentDescription("Título em destaque");
        add(root,titleLogo,margin,px(120),px(325),px(104));
        add(root,byline,margin,px(211),px(460),px(28));
        heroTarget=label(12,"Ver detalhes   ›");
        heroTarget.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        heroTarget.setTextColor(Color.WHITE);heroTarget.setFocusable(true);heroTarget.setVisibility(View.GONE);
        heroTarget.setBackground(null);heroTarget.setPivotX(0);
        heroTarget.setShadowLayer(px(4),0,px(1),Color.BLACK);
        heroTarget.setOnFocusChangeListener((v,on)->{
            heroTarget.setPaintFlags(on?heroTarget.getPaintFlags()|Paint.UNDERLINE_TEXT_FLAG:
                heroTarget.getPaintFlags()&~Paint.UNDERLINE_TEXT_FLAG);
            heroTarget.setTypeface(on?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
            v.animate().scaleX(on?1.09f:1f).scaleY(on?1.09f:1f).setDuration(145).start();
            if(on)goTop();
        });
        heroTarget.setOnClickListener(v->openDetails(active,v));
        add(root,heroTarget,margin,px(246),px(126),px(35));
        clock=label(16,"");clock.setTypeface(Typeface.create("sans-serif-medium",0));
        date=label(12,"");
        add(root,clock,margin,px(18),px(76),px(38));
        add(root,date,margin+px(56),px(18),px(220),px(38));
    }
    void shade(){
        sideShade.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            new int[]{0xc4000309,0x7703060a,0x1904090f,0x00000000,0x06000000}));
        lowerShade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            night?new int[]{0x77000000,0x02000000,0x00000000,0x10000000,0xc4000000,0xff000000}:
                new int[]{0x56000000,0x01000000,0x00000000,0x0cffffff,0xcceaf0f9,0xfff5f8fe}));
        scrollShade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x00000000,night?0xd8000000:0xeaf2f6fb,night?0xe8000000:0xfff2f6fb}));
        featured.setTextColor(Color.WHITE);byline.setTextColor(0xfff4f7fc);
        featured.setShadowLayer(px(5),0,px(2),0xee000000);
        byline.setShadowLayer(px(3),0,px(1),Color.BLACK);
        date.setAlpha(.84f);
    }

    ImageView titleLogo;
    ArrayList<Pick> rotation=new ArrayList<>();
    int cursor,skipFailed;
    boolean foreground;
    final Runnable rotate=new Runnable(){public void run(){
        if(mode!=0||!foreground||detail!=null||rotation.isEmpty())return;
        if(heroTarget.hasFocus()){schedule();return;}
        int next=(cursor+1)%rotation.size();
        if(large.get(rotation.get(next).url)==null){
            fetchHero(rotation.get(next));
            for(int n=2;n<rotation.size();n++){
                int candidate=(cursor+n)%rotation.size();
                if(large.get(rotation.get(candidate).url)!=null){next=candidate;break;}
                if(n==2+skipFailed)fetchHero(rotation.get(candidate));
            }
            if(large.get(rotation.get(next).url)==null){skipFailed=(skipFailed+1)%Math.max(1,rotation.size()-2);root.postDelayed(rotate,4500);return;}
        }
        cursor=next;skipFailed=0;
        displayPick();
    }};
    void schedule(){
        root.removeCallbacks(rotate);
        if(mode==0&&detail==null&&foreground&&rotation.size()>1)root.postDelayed(rotate,20000L);
    }
    static String availability(Pick p){
        String prep=p.service.equals("Netflix")?"na ":p.service.equals("HBO Max")?"na ":"no ";
        return (p.kind==1?"Filme":"Série")+" disponível "+prep+p.service;
    }
    void setRotation(ArrayList<Pick> all){

        if(all.isEmpty())all=new ArrayList<>(initialCatalog().subList(0,8));
        if(active!=null&&large.get(active.url)!=null&&large.get(all.get(0).url)==null){
            Pick held=active;
            for(Pick candidate:all)if(candidate.url.equals(active.url)){held=candidate;break;}
            ArrayList<Pick> ordered=new ArrayList<>();ordered.add(held);
            for(Pick candidate:all)if(!candidate.url.equals(held.url))ordered.add(candidate);
            all=ordered;
        }
        rotation=all;
        if(all.size()>8)rotation=new ArrayList<>(all.subList(0,8));
        all=rotation;
        if(active!=null)for(int i=0;i<all.size();i++){
            if(all.get(i).url.equals(active.url)){cursor=i;active=all.get(i);updateHeroAvailability();return;}
        }
        cursor=0;displayPick();
    }
    void displayPick(){
        active=rotation.isEmpty()?null:rotation.get(cursor);
        heroTarget.setVisibility(active==null?View.GONE:View.VISIBLE);
        featured.setText(active==null?"":active.title);
        updateHeroAvailability();
        featured.setTextSize(0,px(active!=null&&active.title.length()>26?29:36));
        titleLogo.setImageDrawable(null);featured.setVisibility(View.VISIBLE);
        if(active!=null){
            fetchHero(active);applyLogo();
            if(rotation.size()>1)fetchHero(rotation.get((cursor+1)%rotation.size()));
        }
        drawFeature();schedule();
    }
    String ageBR(Pick item){
        if(item.imdb!=null)switch(item.imdb){
            case "tt15574124":return "A18";

            case "tt32278481":return "A14";
            case "tt26443597":return "6";
            case "tt27497448":return "16";
            case "tt42751057":return "14";
            case "tt8599532":return "16";
            case "tt33204276":return "14";
            case "tt3521164":return "L";
            case "tt2953050":return "L";
            case "tt9140554":return "14";
            case "tt8111088":return "14";
            case "tt15239678":return "12";
            case "tt1517268":return "12";
            case "tt3581920":return "16";
            case "tt11198330":return "18";
            case "tt0197139":return "12";
            case "tt2464018":return "12";
            case "tt24018168":return "16";
            case "tt1745960":return "12";
            case "tt12412888":return "10";
            case "tt16358384":return "16";
            case "tt0773262":return "18";
            case "tt9466114":return "16";
            case "tt9777666":return "14";
            case "tt12637874":return "18";
            case "tt1190634":return "18";
            case "tt4574334":return "16";
            case "tt7846844":return "12";
            case "tt13443470":return "16";
            case "tt2463208":return "12";
            case "tt5753856":return "16";
            case "tt4729430":return "10";
            case "tt11737520":return "16";
            case "tt7979580":return "L";
        }
        return "";
    }
    void applyLogo(){
        if(active==null)return;
        Bitmap logo=logos.get(logoKey(active));
        if(logo==null)return;
        titleLogo.setContentDescription(active.title);
        float drawnHeight=Math.min(px(104),px(325)*(float)logo.getHeight()/logo.getWidth());
        titleLogo.setTranslationY(px(104)-drawnHeight);
        titleLogo.setImageBitmap(logo);
        featured.setVisibility(View.INVISIBLE);
    }
    final ExecutorService heroPool=Executors.newFixedThreadPool(2);
    final android.util.LruCache<String,Bitmap> large=new android.util.LruCache<>(3);
    final android.util.LruCache<String,Bitmap> logos=new android.util.LruCache<String,Bitmap>(6144){
        @Override protected int sizeOf(String key,Bitmap value){return Math.max(1,value.getByteCount()/1024);}
    };
    final Set<String> pendingHero=new HashSet<>();
    final ExecutorService logoPool=Executors.newFixedThreadPool(2);
    final Set<String> logoRunning=new HashSet<>();
    final ArrayDeque<Pick> logoQueue=new ArrayDeque<>();
    final android.util.LruCache<String,Long> logoRetry=new android.util.LruCache<>(128);
    static String logoKey(Pick p){return p.imdb==null?p.url:p.imdb;}
    void primeLogo(Pick p,boolean priority){
        if(p==null||p.imdb==null||isDestroyed())return;
        String key=logoKey(p);
        if(logos.get(key)!=null||logoRunning.contains(key))return;
        Long retry=logoRetry.get(key);
        if(retry!=null&&android.os.SystemClock.elapsedRealtime()<retry)return;
        for(Iterator<Pick> it=logoQueue.iterator();it.hasNext();){
            if(logoKey(it.next()).equals(key)){if(!priority)return;it.remove();break;}
        }
        if(priority)logoQueue.addFirst(p);else logoQueue.addLast(p);
        while(logoQueue.size()>16)logoQueue.removeLast();
        pumpLogos();
    }
    void pumpLogos(){
        while(!isDestroyed()&&logoRunning.size()<2&&!logoQueue.isEmpty()){
            Pick item=logoQueue.removeFirst();String key=logoKey(item);
            if(logos.get(key)!=null||!logoRunning.add(key))continue;
            logoPool.execute(()->{
                Bitmap loaded=null;
                try{loaded=asset(item,"logo",520);}catch(Exception ignored){}
                final Bitmap mark=loaded;
                runOnUiThread(()->{
                    logoRunning.remove(key);
                    if(isDestroyed())return;
                    if(mark!=null&&mark.hasAlpha()&&mark.getWidth()>mark.getHeight()){
                        logos.put(key,mark);logoRetry.remove(key);
                        if(active!=null&&key.equals(logoKey(active)))applyLogo();
                    }else logoRetry.put(key,android.os.SystemClock.elapsedRealtime()+60000L);
                    pumpLogos();
                });
            });
        }
    }
    boolean detailTitleChosen;
    void chooseDetailTitle(){
        if(detailTitleChosen||current==null||infoPanel==null)return;
        detailTitleChosen=true;
        Pick p=current;
        Bitmap mark=logos.get(logoKey(p));
        if(mark==null&&active!=null&&active.url.equals(p.url)&&titleLogo.getDrawable() instanceof android.graphics.drawable.BitmapDrawable)
            mark=((android.graphics.drawable.BitmapDrawable)titleLogo.getDrawable()).getBitmap();
        if(mark!=null){
            ImageView logo=new ImageView(this);
            logo.setScaleType(ImageView.ScaleType.FIT_START);logo.setContentDescription(p.title);
            logo.setImageBitmap(mark);add(infoPanel,logo,px(48),px(65),px(375),px(94));
        }else{
            TextView title=detailText(p.title,p.title.length()>29?31:38,Color.WHITE,46,64,560,94,2);
            title.setTypeface(Typeface.create("sans-serif-medium",0));title.setGravity(Gravity.BOTTOM);
        }
    }
    void fetchHero(Pick p){
        primeLogo(p,true);
        if(isDestroyed()||large.get(p.url)!=null||!pendingHero.add(p.url))return;
        heroPool.execute(()->{
            try{
                Bitmap bg=large.get(p.url)==null?wideArt(p):null;
                if(bg!=null){
                    large.put(p.url,bg);
                    android.util.Log.i("VibeArt","banner "+bg.getWidth()+"x"+bg.getHeight()+" viewport "+w+"x"+h);
                }
                runOnUiThread(()->{if(isDestroyed())return;
                    if(active!=null&&active.url.equals(p.url)){if(mode==0)drawFeature();else colorWash();}
                    if(scene!=null&&current!=null&&current.url.equals(p.url)&&bg!=null){scene.setImageBitmap(bg);prepareGlass(bg,true);}});
            }catch(Exception ignored){}finally{runOnUiThread(()->pendingHero.remove(p.url));}
        });
    }

    void drawFeature(){
        Bitmap image=active==null?null:large.get(active.url);
        String key=active==null?"":active.url+(image==null?"-placeholder":"-art");
        if(drawn.equals(key))return;
        drawn=key;prepareGlass(image,false);
        if(image!=null&&mode==0&&active!=null&&active.imdb!=null&&!active.url.equals(prefs.getString("homeBanner48","")))
            prefs.edit().putString("homeBanner48",active.url).apply();
        backdrop.animate().cancel();
        under.setImageDrawable(backdrop.getDrawable());
        if(image!=null)backdrop.setImageBitmap(image);
        else if(active!=null){
            float hue=Math.abs(active.title.hashCode()%360);
            GradientDrawable glow=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Color.HSVToColor(new float[]{hue,.45f,.77f}),Color.HSVToColor(new float[]{hue,.72f,.32f}),0xff070911});
            glow.setGradientType(GradientDrawable.RADIAL_GRADIENT);glow.setGradientCenter(.74f,.28f);glow.setGradientRadius(px(420));
            backdrop.setImageDrawable(glow);
        }else{under.setImageDrawable(null);backdrop.setImageDrawable(null);return;}
        if(image==null||under.getDrawable()==null){backdrop.setAlpha(1f);under.setImageDrawable(null);return;}
        backdrop.setAlpha(0f);backdrop.animate().alpha(1f).setDuration(340).withEndAction(()->under.setImageDrawable(null)).start();
    }

    void paint(){
        night=dark();if(mode!=0&&wash!=null)colorWash();ink=night?0xfff4f6fc:0xff172437;
        shade();panel=lighterSurface(night?0xb013161d:0xbeffffff);accent=night?0xff88d5ff:0xff005a9e;
        root.setBackground(night?new ColorDrawable(Color.BLACK):new GradientDrawable(
            GradientDrawable.Orientation.TL_BR,new int[]{0xffc5e7ef,0xffe1edfa,0xfff8dfcd}));
        for(TextView t:new TextView[]{clock,date,temp,details,place,searchButton,heading}) t.setTextColor(ink);
        clock.setTextColor(Color.WHITE);date.setTextColor(Color.WHITE);
        clock.setShadowLayer(px(3),0,1,Color.BLACK);date.setShadowLayer(px(3),0,1,Color.BLACK);
        styleExtra();styleDashboard();styleTabs(); for(TextView t:hours)t.setTextColor(ink); hours[0].setBackground(box(panel,12,false));highlight(searchButton,searchButton.hasFocus());highlight(weather,weather.hasFocus());
        for(View tile:tiles){
            FrameLayout f=(FrameLayout)tile;
            ((TextView)f.getChildAt(1)).setTextColor(ink);
            highlight(tile,tile.hasFocus());
        }
    }
    void highlight(View v,boolean on){
        if(v==searchButton||v==weather)glass(v,v==searchButton?30:widgetState==1?17:20,on,false);
        else {
            FrameLayout f=(FrameLayout)v;
            f.getChildAt(0).setBackground(box(panel,13,false));
            f.getChildAt(2).setBackground(ring(13,on));
        }
    }
    void bind(View v,int index){
        v.setFocusable(true);
        v.setOnFocusChangeListener((a,on)->{
            highlight(a,on);
            float scale=on?(index<0?1.02f:1.05f):1;
            a.animate().cancel();
            a.animate().scaleX(scale).scaleY(scale).setDuration(155)
                .setInterpolator(new DecelerateInterpolator()).start();
            if(on&&a==weather&&widgetState!=1)goTop();if(a==weather)updateWidgets(true);
            if(on&&index>=0){int pos=tiles.indexOf(a);if(pos>=0){selected=pos;reveal(pos);}}
        });
    }
    void reveal(int index){
        int top=px(GRID_Y-TOP)+offset+index/6*row, y=window.getScrollY(), height=window.getHeight();
        int target=Math.max(0,Math.max(top+row-height,Math.min(top,y)));
        if(scroll!=null)scroll.cancel();
        if(y!=target){
            scroll=ObjectAnimator.ofInt(window,"scrollY",y,target);
            scroll.setDuration(190);scroll.setInterpolator(new DecelerateInterpolator());scroll.start();
        }
    }
    ArrayList<View> beforeMove;
    String movingProfile;
    TextView moveHelp;
    int eatenKey=-1;
    static int moveTarget(int pos,int count,int k){
        if(k==19&&pos>=6)return pos-6;
        if(k==20&&pos/6<(count-1)/6)return Math.min(count-1,pos+6);
        if(k==21&&pos>0)return pos-1;
        if(k==22&&pos+1<count)return pos+1;
        return pos;
    }
    static List<String> mergeOrder(List<String> previous,List<String> visible){
        ArrayList<String> merged=new ArrayList<>();int next=0;
        for(String pkg:previous){
            if(!visible.contains(pkg))merged.add(pkg);
            else if(next<visible.size())merged.add(visible.get(next++));
        }
        while(next<visible.size())merged.add(visible.get(next++));
        return merged;
    }
    void beginMove(View tile){
        if(tiles.size()<2){message("É preciso ter pelo menos dois aplicativos visíveis.");return;}
        if(mode!=0||!tiles.contains(tile)||beforeMove!=null)return;
        beforeMove=new ArrayList<>(tiles);movingProfile=profileKey();
        selected=tiles.indexOf(tile);tile.requestFocus();tile.bringToFront();reveal(selected);
        moveHelp=label(13,"");moveHelp.setGravity(Gravity.CENTER);moveHelp.setTextColor(Color.WHITE);
        moveHelp.setBackground(box(lighterSurface(0xf0142337),18,false));
        add(root,moveHelp,(w-px(548))/2,px(241),px(548),px(42));
        updateMoveHint();
    }
    void updateMoveHint(){
        moveHelp.setText("Posição "+(selected+1)+" de "+tiles.size()+"     •     Setas para mover     •     OK salva     •     Voltar cancela");
    }
    void positionTiles(){
        int step=(w-w/10+px(16))/6;
        for(int i=0;i<tiles.size();i++){
            View tile=tiles.get(i);
            FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)tile.getLayoutParams();
            int x=w/20+i%6*step,y=offset+i/6*row+px(6);
            if(lp.leftMargin==x&&lp.topMargin==y)continue;
            float dx=tile.getX()-x,dy=tile.getY()-y;
            tile.animate().cancel();lp.leftMargin=x;lp.topMargin=y;tile.setLayoutParams(lp);
            tile.setTranslationX(dx);tile.setTranslationY(dy);
            float scale=tile.hasFocus()?1.05f:1;
            tile.animate().translationX(0f).translationY(0f).scaleX(scale).scaleY(scale)
                .setDuration(155).setInterpolator(new DecelerateInterpolator()).start();
        }
        reveal(selected);
    }
    void finishMove(boolean save){
        if(beforeMove==null)return;
        if(save&&movingProfile.equals(profileKey())){
            String key=movingProfile+".appOrder";
            String prior=prefs.getString(key,"");
            List<String> previous=prior.isEmpty()?Collections.emptyList():Arrays.asList(prior.split(","));
            List<String> visible=new ArrayList<>();for(View tile:tiles)visible.add((String)tile.getTag());
            prefs.edit().putString(key,android.text.TextUtils.join(",",mergeOrder(previous,visible))).apply();
            signature="";request++;message("Ordem dos aplicativos salva");
        }else{
            selected=beforeMove.indexOf(tiles.get(selected));tiles.clear();tiles.addAll(beforeMove);positionTiles();
        }
        root.removeView(moveHelp);moveHelp=null;beforeMove=null;
    }
    int testStep;
    TextView remoteHint;
    final Runnable expireTest=()->stopRemoteTest("timeout");
    void checkRemoteTest(Intent i){
        if(!i.getBooleanExtra("vibe_remote_test",false))return;
        i.removeExtra("vibe_remote_test");
        root.post(()->{if(!isDestroyed()&&window!=null&&foreground)startRemoteTest();});
    }
    void startRemoteTest(){
        if(testStep!=0)stopRemoteTest("restart");
        resetHome("prepare-test");
        visitCatalog(1,true);
        remoteHint=label(14,"Pressione somente a CASINHA do controle   •   Voltar cancela");
        remoteHint.setTextColor(Color.WHITE);remoteHint.setGravity(Gravity.CENTER);
        remoteHint.setBackground(box(0xfa13243a,14,false));
        add(root,remoteHint,w/20,px(76),w-w/10,px(64));
        testStep=2;
        root.postDelayed(expireTest,90000);
        root.postDelayed(offerMenu,15000);
        android.util.Log.i("VibeTest","BEGIN HOME ONLY connected="+filterConnected);
    }
    final Runnable offerMenu=()->{
        if(testStep==2&&remoteHint!=null){
            remoteHint.setText("Tente a casinha novamente ou pressione ☰ para escolher Menu como atalho");
            android.util.Log.i("VibeTest","No recognized Home after 15s");
        }
    };
    void stopRemoteTest(String result){
        root.removeCallbacks(offerMenu);
        root.removeCallbacks(expireTest);
        if(remoteHint!=null)root.removeView(remoteHint);
        remoteHint=null;testStep=0;
        android.util.Log.i("VibeTest","END "+result+" page="+mode);
    }
    static boolean alternateHome(int k){
        return k==KeyEvent.KEYCODE_MENU||k==KeyEvent.KEYCODE_TV_CONTENTS_MENU||
            k==KeyEvent.KEYCODE_TV_MEDIA_CONTEXT_MENU||k==KeyEvent.KEYCODE_APP_SWITCH||
            k==KeyEvent.KEYCODE_GUIDE||k==KeyEvent.KEYCODE_BOOKMARK;
    }
    static boolean remoteCandidate(int code,int scan){
        if(code==KeyEvent.KEYCODE_HOME||code==KeyEvent.KEYCODE_BACK||code==KeyEvent.KEYCODE_ESCAPE||
            code==KeyEvent.KEYCODE_BUTTON_B||code==KeyEvent.KEYCODE_POWER||code==KeyEvent.KEYCODE_TV_POWER||
            code==KeyEvent.KEYCODE_VOLUME_DOWN||code==KeyEvent.KEYCODE_VOLUME_UP||code==KeyEvent.KEYCODE_VOLUME_MUTE||
            code==KeyEvent.KEYCODE_ENTER||(code>=19&&code<=23))return false;
        return alternateHome(code)||scan==102||scan==172||
            (code==KeyEvent.KEYCODE_UNKNOWN&&scan>0)||
            (code>=KeyEvent.KEYCODE_F1&&code<=KeyEvent.KEYCODE_F12)||
            code==KeyEvent.KEYCODE_TV||code==KeyEvent.KEYCODE_TV_INPUT||
            code==KeyEvent.KEYCODE_SETTINGS||code==KeyEvent.KEYCODE_ALL_APPS||
            code==KeyEvent.KEYCODE_TV_MEDIA_CONTEXT_MENU||code==KeyEvent.KEYCODE_TV_TIMER_PROGRAMMING||
            code==KeyEvent.KEYCODE_EXPLORER||code==KeyEvent.KEYCODE_WINDOW||
            code==KeyEvent.KEYCODE_MOVE_HOME||code==KeyEvent.KEYCODE_NOTIFICATION||
            code==KeyEvent.KEYCODE_INFO||code==KeyEvent.KEYCODE_TV_DATA_SERVICE||
            code==KeyEvent.KEYCODE_PROG_RED||code==KeyEvent.KEYCODE_PROG_GREEN||
            code==KeyEvent.KEYCODE_PROG_YELLOW||code==KeyEvent.KEYCODE_PROG_BLUE||
            (code>=KeyEvent.KEYCODE_VIDEO_APP_1&&code<=KeyEvent.KEYCODE_DEMO_APP_4);
    }
    String remoteId(KeyEvent e){
        InputDevice d=e.getDevice();
        if(d==null||d.isVirtual())return "";
        return d.getDescriptor()+":"+e.getKeyCode()+":"+e.getScanCode();
    }
    boolean mappedHome(KeyEvent e){
        if(!remoteCandidate(e.getKeyCode(),e.getScanCode()))return false;
        String binding=prefs.getString("remoteHome20","");
        return !binding.isEmpty()&&binding.equals(remoteId(e));
    }
    boolean tryRemoteKey(KeyEvent e){
        if(testStep!=2||!hasWindowFocus()||!remoteCandidate(e.getKeyCode(),e.getScanCode()))return false;
        if(e.getAction()!=KeyEvent.ACTION_DOWN||e.getRepeatCount()!=0)return true;
        String value=remoteId(e);
        if(value.isEmpty())return false;
        stopRemoteTest("alternate "+e.getKeyCode()+" scan="+e.getScanCode());
        builder("Usar esta tecla para voltar ao Início?").setMessage("A TV enviou "+KeyEvent.keyCodeToString(e.getKeyCode())+". Usar essa tecla como Home somente no OrbTV?")
            .setPositiveButton("Sim, usar",(d,j)->{
                prefs.edit().putString("remoteHome20",value).apply();resetHome("custom-home");
            }).setNegativeButton("Cancelar",null).show();
        return true;
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        int k=e.getKeyCode();
        if(mappedHome(e))k=KeyEvent.KEYCODE_HOME;
        else if(tryRemoteKey(e))return true;
        if(k==eatenKey){
            if(e.getAction()==KeyEvent.ACTION_UP){eatenKey=-1;return true;}
            if(e.getRepeatCount()>0)return true;
            eatenKey=-1;
        }
        if(beforeMove!=null&&k!=KeyEvent.KEYCODE_HOME){
            boolean ok=k==23||k==66||k==96||k==160;
            boolean cancel=k==4||k==111||k==97;
            if(ok||cancel||(k>=19&&k<=22)){
                if(e.getAction()==KeyEvent.ACTION_DOWN){
                    if(ok||cancel){eatenKey=k;finishMove(ok);}
                    else{
                        int target=moveTarget(selected,tiles.size(),k);
                        if(target!=selected){
                            View tile=tiles.remove(selected);tiles.add(target,tile);
                            selected=target;positionTiles();updateMoveHint();
                        }
                    }
                }
                return true;
            }
        }
        if(k==KeyEvent.KEYCODE_BACK||k==KeyEvent.KEYCODE_ESCAPE||k==KeyEvent.KEYCODE_BUTTON_B||k==KeyEvent.KEYCODE_HOME){
            if(e.getAction()==KeyEvent.ACTION_DOWN&&e.getRepeatCount()==0){
                if(k==KeyEvent.KEYCODE_HOME)resetHome("home-key");
                else onBackPressed();
            }
            return true;
        }
        if(extraPage!=null)return super.dispatchKeyEvent(e);
        if(detail!=null){
            if(leaving)return true;
            if(k>=19&&k<=22){
                if(e.getAction()==KeyEvent.ACTION_DOWN){
                    View focused=getCurrentFocus();
                    if(focused==searchButton||focused==profile){
                        if(k==20&&!choices.isEmpty())choices.get(Math.max(0,Math.min(choice,choices.size()-1))).requestFocus();
                        else if(k==21)searchButton.requestFocus();else if(k==22)profile.requestFocus();
                    }else if(k==19){searchButton.requestFocus();}
                    else if(!choices.isEmpty()){
                        int next=Math.min(choices.size()-1,Math.max(0,choice+(k==21?-1:k==22?1:0)));
                        choices.get(next).requestFocus();
                    }
                }
                return true;
            }
            return super.dispatchKeyEvent(e);
        }
        if(k<19||k>22||searchButton==null)return super.dispatchKeyEvent(e);
        if(e.getAction()!=KeyEvent.ACTION_DOWN)return true;
        View f=getCurrentFocus();
        int top=Arrays.asList(nav).indexOf(f);
        int card=cards.indexOf(f);
        if(mode==0&&videoMove(f,k))return true;
        if(mode!=0&&shelfMove(f,k))return true;
        if(top>=0){
            int target=tabTarget(top,k,nav.length);
            if(target!=top){
                if(target<3&&target!=mode)visitCatalog(target,true);
                else nav[target].requestFocus();
            }
            if(k==20){View right=rightWidget();(top<3&&heroTarget.isShown()?heroTarget:(top<3||right==null?weather:right)).requestFocus();}
        }else if(f==heroTarget){
            if(k==19)tabs[mode].requestFocus();
            if(k==20)weather.requestFocus();
        }else if(f==weather||f==agenda||f==ramCard){
            View right=rightWidget();
            if(k==21)weather.requestFocus();
            if(k==22&&right!=null)right.requestFocus();
            if(k==19)(f==weather?(heroTarget.isShown()?heroTarget:tabs[mode]):profile).requestFocus();
            if(k==20){if(mode!=0)enterShelf();else if(cards.isEmpty())down();else cards.get(f==weather?0:Math.min(3,cards.size()-1)).requestFocus();}
        }else if(card>=0){
            if(k==19){
                View right=rightWidget();
                if(card>=4)cards.get(card-4).requestFocus();
                else (card<2||right==null?weather:right).requestFocus();
            }
            if(k==20){
                if(card/4<(cards.size()-1)/4)cards.get(Math.min(card+4,cards.size()-1)).requestFocus();
                else if(!videoCards.isEmpty())videoCards.get(Math.min(card,videoCards.size()-1)).requestFocus();
                else if(!tiles.isEmpty())tiles.get(Math.min(tiles.size()-1,card*5/3)).requestFocus();
            }
            if(k==21||k==22){
                int n=card+(k==21?-1:1);
                if(n>=0&&n<cards.size())cards.get(n).requestFocus();
                else if(shownPage==0&&picks.size()>4){start=(start+(k==21?picks.size()-1:1))%picks.size();updateCards();}
            }
        }else if(mode==0&&!tiles.isEmpty()){
            int n=selected;
            if(k==19&&n<6){if(!videoCards.isEmpty())videoCards.get(Math.min(videoCards.size()-1,Math.round(n*3f/5))).requestFocus();else if(cards.isEmpty())weather.requestFocus();else cards.get(Math.min(cards.size()-1,Math.round(n*3f/5))).requestFocus();return true;}
            if(k==19)n-=6;
            if(k==20&&n/6<(tiles.size()-1)/6)n=Math.min(n+6,tiles.size()-1);
            if(k==21&&n%6>0)n--;
            if(k==22&&n%6<5)n++;
            if(n>=0&&n<tiles.size())tiles.get(n).requestFocus();
        }
        return true;
    }
    static class BackApi {
        static void install(MainActivity a){
            a.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,a::onBackPressed);
        }
    }
    AlertDialog currentDialog;
    static final class PageHistory {
        final ArrayDeque<Integer> stack=new ArrayDeque<>();
        void remember(int from,int to){
            if(from==to)return;
            if(stack.size()>=64)stack.removeFirst();
            stack.addLast(from);
        }
        int previous(int current){
            return stack.isEmpty()?current:stack.removeLast();
        }
        void clear(){stack.clear();}
    }
    final PageHistory pages=new PageHistory();
    int homeOffset;
    static int tabTarget(int top,int key,int count){
        return key==21&&top>0?top-1:key==22&&top+1<count?top+1:top;
    }
    void visitCatalog(int next,boolean remember){
        if(next==mode){if(mode==0)restoreHomeSurface();return;}
        if(remember)pages.remember(mode,next);
        if(mode==0)homeOffset=window.getScrollY();
        else retainGrid();
        request++;
        rowGeneration++;mode=next;tabs[mode].requestFocus();styleTabs();
        catalogLayout(mode!=0);
        if(mode!=0){
            if(!reuseGrid(true))showCached();
        }else{restoreHomeSurface();window.scrollTo(0,homeOffset);syncVideosIfDue();}
        if(!loaded||searchIndex.isEmpty()||(mode==0&&homeGrid==null))apps();
        else if(needsRefresh||(mode==0&&homeDirty))deferRefresh();
    }
    void resetHome(String source){
        closeExtra();
        rowGeneration++;int phase=testStep;
        pages.clear();homeOffset=0;returnQuery=null;
        finishMove(false);
        pendingHome=false;
        clearDetail(false);
        android.util.Log.i("VibeNav",source+" from="+mode+" to=0");
        if(currentDialog!=null&&currentDialog.isShowing())currentDialog.dismiss();
        if(window==null||tabs[0]==null)return;
        
        if(scroll!=null)scroll.cancel();
        for(Shelf r:shelves)if(r.motion!=null)r.motion.cancel();
        boolean refresh=mode!=0||shownPage!=0;
        if(refresh){retainGrid();request++;}
        boolean shifted=start!=0;
        mode=0;selected=0;start=0;if(refresh)catalogLayout(false);
        window.scrollTo(0,0);
        tabs[0].requestFocus();
        styleTabs();
        tabs[0].animate().cancel();
        tabs[0].setAlpha(.55f);
        tabs[0].animate().alpha(1f).setDuration(220).start();
        if(shifted&&!cards.isEmpty())updateCards();
        restoreHomeSurface();
        if(initialHome||!loaded)apps();
        else if(homeDirty||needsRefresh||changedDuringDetails)deferRefresh();
        root.post(()->{
            if(mode==0&&detail==null&&!isDestroyed()&&tabs[0].hasFocus())window.scrollTo(0,0);
        });
        if(phase!=0){
            boolean ok=phase==2&&mode==0&&window.getScrollY()==0&&tabs[0].hasFocus();
            stopRemoteTest((ok?"HOME OK ":"CHECK HOME ")+source);
            if(ok)message("Voltar e Home reconhecidos pelo OrbTV");
        }
        android.util.Log.i("VibeNav","reset page="+mode+" scroll="+window.getScrollY()+" tab="+tabs[0].hasFocus());
    }
    @Override public void onBackPressed(){
        if(extraPage!=null){closeExtra();return;}
        if(currentDialog!=null&&currentDialog.isShowing()){currentDialog.cancel();return;}
        if(beforeMove!=null){finishMove(false);return;}
        if(detail!=null){clearDetail(true);return;}
        if(window==null)return;
        if(testStep!=0){stopRemoteTest("cancelled by back");return;}
        int previous=pages.previous(mode);
        android.util.Log.i("VibeNav","back from="+mode+" to="+previous);
        if(previous!=mode)visitCatalog(previous,false);

    }

    static String contentId(Pick p){return p.kind+":"+p.titleKey();}
    static int premiere(Pick p){
        switch(plain(p.title)){
            case "the boys":return 20260400;
            case "os outros":return 20260000;
            case "one piece":return 20260300;
            case "a casa do dragao":return 20260600;
            case "zootopia 2":return 20260300;
            case "enola holmes 3":return 20260700;
            case "quem ama cuida":return 20260500;
            case "jovem sherlock":case "madison":return 20260300;
            case "o cavaleiro dos sete reinos":return 20260100;
            default:return p.fresh;
        }
    }
    static ArrayList<Pick> banners(List<Pick> index,int today){
        Calendar cutoff=Calendar.getInstance();
        cutoff.set(today/10000,(today/100)%100-1,today%100);
        cutoff.add(Calendar.YEAR,-1);
        int earliest=cutoff.get(Calendar.YEAR)*10000+(cutoff.get(Calendar.MONTH)+1)*100+cutoff.get(Calendar.DAY_OF_MONTH);
        ArrayList<Pick> sorted=new ArrayList<>();
        for(Pick p:index)if(p.fresh==0||p.fresh<=today)sorted.add(p);
        Collections.sort(sorted,(a,b)->Integer.compare(b.fresh,a.fresh));
        ArrayList<Pick> out=new ArrayList<>();
        Set<String> titles=new HashSet<>(),services=new HashSet<>();
        for(int pass=0;pass<3;pass++){
            for(Pick p:sorted){
                if(out.size()>=8)return out;
                if(pass<2&&p.fresh<earliest)continue;
                if(pass==0&&services.contains(p.pkg))continue;
                if(!titles.add(contentId(p)))continue;
                out.add(p);services.add(p.pkg);
            }
            if(pass==1&&!out.isEmpty())break;
        }
        return out;
    }
    static Set<String> genres(String title,String codes){
        String tags="";
        switch(plain(title)){
            case "enola holmes":case "enola holmes 3":case "jovem sherlock":tags="mystery crime adventure period";break;
            case "peaky blinders o homem imortal":tags="crime period drama thriller";break;
            case "supergirl":tags="superhero science_fiction action adventure";break;
            case "zootopia 2":tags="animation family comedy mystery";break;
            case "o cavaleiro dos sete reinos":case "a casa do dragao":tags="fantasy adventure drama period";break;
            case "quem ama cuida":tags="drama romance crime";break;
            case "madison":tags="drama western family";break;
            case "moana":case "encanto":case "klaus":tags="animation family fantasy music";break;
            case "loki":tags="superhero science_fiction fantasy adventure";break;
            case "the mandalorian":tags="science_fiction adventure western action";break;
            case "duna parte dois":tags="science_fiction adventure drama action";break;
            case "barbie":tags="comedy fantasy adventure";break;
            case "the last of us":case "fallout":tags="science_fiction drama survival action";break;
            case "o auto da compadecida":tags="comedy fantasy brazil adventure";break;
            case "minha mae e uma peca":tags="family brazil comedy";break;
            case "os outros":tags="brazil drama thriller crime";break;
            case "top gun maverick":tags="action adventure drama";break;
            case "sonic 2":case "a familia mitchell e a revolta das maquinas":tags="family comedy adventure animation action";break;
            case "tulsa king":tags="crime comedy drama";break;
            case "dexter":tags="crime drama thriller mystery";break;
            case "uma ideia de voce":tags="romance drama music";break;
            case "a guerra do amanha":case "o projeto adam":tags="science_fiction action adventure";break;
            case "the boys":tags="superhero action comedy drama";break;
            case "stranger things":case "dark":tags="science_fiction mystery thriller drama";break;
            case "wandinha":tags="mystery fantasy comedy thriller";break;
            case "one piece":tags="fantasy adventure action comedy";break;
        }
        Set<String> result=new LinkedHashSet<>();
        addGenres(result,tags);addGenres(result,codes);
        if(result.contains("anime"))result.add("animation");
        return result;
    }
    static void addGenres(Set<String> result,String codes){
        if(codes==null||codes.isEmpty())return;
        String normalized=codes.toLowerCase(Locale.ROOT);
        if(normalized.indexOf(' ')>=0||normalized.indexOf('-')>=0){
            normalized=normalized.replace("based on a true story","based_on_true_story")
                .replace("based on true events","based_on_true_story").replace("based on true story","based_on_true_story")
                .replace("baseado em fatos reais","based_on_true_story").replace("baseados em fatos reais","based_on_true_story")
                .replace("baseada em fatos reais","based_on_true_story").replace("baseadas em fatos reais","based_on_true_story")
                .replace("ficção científica","science_fiction").replace("ficcao cientifica","science_fiction")
                .replace("science fiction","science_fiction").replace("sci-fi","science_fiction");
        }
        for(String tag:normalized.split("[,;|/ ]+")){
            switch(tag){
                case "":case "movies":case "entertainment":continue;
                case "biografia":case "biográfico":case "biografico":case "biographical":case "biopic":tag="biography";break;
                case "true_story":case "based_on_a_true_story":case "based_on_true_events":case "baseado_em_fatos_reais":tag="based_on_true_story";break;
                case "sci_fi":case "scifi":case "ficcao_cientifica":case "ficção_científica":tag="science_fiction";break;
                case "ação":case "acao":tag="action";break;
                case "aventura":tag="adventure";break;
                case "animação":case "animacao":tag="animation";break;
                case "animes":tag="anime";break;
                case "comédia":case "comedia":tag="comedy";break;
                case "documentário":case "documentario":tag="documentary";break;
                case "fantasia":tag="fantasy";break;
                case "lgbtq+":tag="lgbtq";break;
                case "suspense":case "thriller":tag="thriller";break;
                case "action_adventure":result.add("action");tag="adventure";break;
                case "sci_fi_fantasy":result.add("science_fiction");tag="fantasy";break;
                case "animated":tag="animation";break;
                case "terror":tag="horror";break;
            }
            result.add(tag);
        }
    }
    static String genreLabel(Pick p){
        Set<String> tags=genres(p.title,p.genres);
        ArrayList<String> labels=new ArrayList<>();
        if(tags.contains("action"))labels.add("Ação");
        if(tags.contains("adventure"))labels.add("Aventura");
        if(tags.contains("animation"))labels.add("Animação");
        if(tags.contains("anime"))labels.add("Anime");
        if(tags.contains("biography"))labels.add("Biografia");
        if(tags.contains("based_on_true_story"))labels.add("Baseado em fatos reais");
        if(tags.contains("comedy"))labels.add("Comédia");
        if(tags.contains("crime"))labels.add("Crime");
        if(tags.contains("documentary"))labels.add("Documentário");
        if(tags.contains("drama"))labels.add("Drama");
        if(tags.contains("fantasy"))labels.add("Fantasia");
        if(tags.contains("science_fiction"))labels.add("Ficção científica");
        if(tags.contains("war"))labels.add("Guerra");
        if(tags.contains("family"))labels.add("Família");
        if(tags.contains("lgbtq"))labels.add("LGBTQ+");
        if(tags.contains("mystery"))labels.add("Mistério");
        if(tags.contains("music"))labels.add("Musical");
        if(tags.contains("period"))labels.add("Época");
        if(tags.contains("romance"))labels.add("Romance");
        if(tags.contains("thriller"))labels.add("Suspense");
        if(tags.contains("horror"))labels.add("Terror");
        if(tags.contains("western"))labels.add("Faroeste");
        if(tags.contains("superhero"))labels.add("Super-heróis");
        if(tags.contains("survival"))labels.add("Sobrevivência");
        return labels.isEmpty()?"Não informado":android.text.TextUtils.join(" · ",labels);
    }
    static class Taste {
        Set<String> seen=new HashSet<>();
        Map<String,Double> weights=new HashMap<>();
        void add(String key,double value){weights.put(key,(weights.containsKey(key)?weights.get(key):0d)+value);}
        double get(String key){return Math.log1p(weights.containsKey(key)?weights.get(key):0d);}
        void watch(String title,int kind,String pkg,String codes,double weight){
            if(!seen.add(kind+":"+plain(title)))return;
            for(String tag:genres(title,codes))add(tag,weight);
            add("kind"+kind,weight);add("app"+pkg,weight);
        }
        double affinity(Pick p){
            Set<String> tags=genres(p.title,p.genres);
            double sum=0;for(String tag:tags)sum+=get(tag);
            return 4*sum/Math.sqrt(1+tags.size())+get("kind"+p.kind)+.65*get("app"+p.pkg);
        }
    }
    static ArrayList<Pick> highlights(List<Pick> index,List<Pick> banner,Taste taste,int day){
        ArrayList<Pick> pool=new ArrayList<>(),out=new ArrayList<>();
        Set<String> hero=new HashSet<>(),used=new HashSet<>(),services=new HashSet<>();
        for(Pick p:banner)hero.add(contentId(p));
        Map<Pick,Double> scores=new HashMap<>();
        for(Pick p:index){
            String id=contentId(p);
            if(taste.seen.contains(id)||!used.add(id))continue;
            double jitter=((id+"-"+day).hashCode()&0xffff)/65536d;
            scores.put(p,taste.affinity(p)+jitter*.16-(hero.contains(id)?1.25:0));
            pool.add(p);
        }
        while(!pool.isEmpty()&&out.size()<24){
            Pick best=null;double max=-Double.MAX_VALUE;
            for(Pick p:pool){
                double score=scores.get(p)-(services.contains(p.pkg)&&out.size()<4?.65:0);
                if(score>max){max=score;best=p;}
            }
            out.add(best);services.add(best.pkg);pool.remove(best);
        }
        return out;
    }
    String historyKey(){return profileKey()+".watched10";}
    static boolean meaningful(long at,long length){return at>=60000&&(length<=0||at<=length);}
    Taste history(String key,List<Pick> index,Set<String> installedPkgs){
        Taste t=new Taste();
        Set<String> marked=prefs.getStringSet(key,Collections.emptySet());
        for(Pick p:index)if(marked.contains(contentId(p)))t.watch(p.title,p.kind,p.pkg,p.genres,1);
        if(Build.VERSION.SDK_INT<26||!prefs.getBoolean(key+".tv",true))return t;
        try(Cursor c=getContentResolver().query(android.media.tv.TvContract.WatchNextPrograms.CONTENT_URI,
            new String[]{"package_name","title","type","last_playback_position_millis","duration_millis",
                "canonical_genre","last_engagement_time_utc_millis","watch_next_type"},null,null,null)){
            while(c!=null&&c.moveToNext()){
                String pkg=c.getString(0),title=c.getString(1);
                if(title==null||title.trim().isEmpty()||!installedPkgs.contains(pkg)||c.isNull(2)||c.getInt(7)!=0)continue;
                int type=c.getInt(2);
                if(type<0||type>3||!meaningful(c.getLong(3),c.getLong(4)))continue;
                long age=c.getLong(6)>0?Math.max(0L,System.currentTimeMillis()-c.getLong(6)):0L;
                if(age>180L*86400000L)continue;
                t.watch(title,type==0?1:2,pkg,c.getString(5),1.0/(1+age/2592000000d));
            }
        }catch(Exception unavailable){android.util.Log.i("VibeNav","Watch Next unavailable");}
        return t;
    }
    void historySettings(){
        String key=historyKey();
        boolean shared=prefs.getBoolean(key+".tv",true);
        dialog("Recomendações",new String[]{shared?"Parar de usar o progresso compartilhado da TV":"Usar o progresso compartilhado da TV","Limpar marcações de Já assisti"},i->{
            if(i==0){prefs.edit().putBoolean(key+".tv",!shared).apply();invalidateRows();apps();}
            else builder("Limpar marcações deste perfil?").setMessage("O histórico dos aplicativos será preservado.")
                .setPositiveButton("Limpar",(d,j)->{prefs.edit().remove(key).apply();invalidateRows();apps();}).setNegativeButton("Cancelar",null).show();
        });
    }
    static String customKey(String base,String name){return base+".custom."+name;}
    void changeList(Pick item,String viewer,String name,boolean create){
        if(!viewer.equals(historyKey()))return;
        String key=name==null?viewer+".list":customKey(viewer,name);
        Set<String> ids=new HashSet<>(prefs.getStringSet(key,Collections.emptySet()));
        Set<String> names=new HashSet<>(prefs.getStringSet(viewer+".names",Collections.emptySet()));
        if(create){
            for(String n:names)if(n.equalsIgnoreCase(name)){message("Já existe uma lista com esse nome.");return;}
            names.add(name);
        }
        String id=contentId(item);
        boolean add=ids.add(id);if(!add)ids.remove(id);
        if(name!=null&&ids.isEmpty())names.remove(name);
        prefs.edit().putStringSet(key,ids).putStringSet(viewer+".names",names).apply();invalidateRows();
        message((add?"Adicionado a ":"Removido de ")+(name==null?"Minha lista":name));
        if(mode!=0&&detail==null){showCached();apps();}
    }
    void chooseList(Pick item){
        String viewer=historyKey(),id=contentId(item);
        List<String> labels=new ArrayList<>(prefs.getStringSet(viewer+".names",Collections.emptySet()));
        Collections.sort(labels,String.CASE_INSENSITIVE_ORDER);
        labels.add(0,null);
        ArrayList<String> options=new ArrayList<>();
        options.add("+  Criar lista");
        for(String name:labels){
            String key=name==null?viewer+".list":customKey(viewer,name);
            options.add((prefs.getStringSet(key,Collections.emptySet()).contains(id)?"Remover de  ·  ":"Adicionar a  ·  ")+(name==null?"Minha lista":name));
        }
        dialog(item.title,options.toArray(new String[0]),i->{
            if(i>0){changeList(item,viewer,labels.get(i-1),false);return;}
            EditText input=new EditText(this);input.setSingleLine(true);input.setHint("Ex.: Noite de cinema");
            input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(36)});
            builder("Criar lista com este título").setView(input).setPositiveButton("Salvar",(d,j)->{
                String name=input.getText().toString().trim();
                if(name.isEmpty()||name.equalsIgnoreCase("Minha lista")){message("Escolha outro nome para a lista.");return;}
                changeList(item,viewer,name,true);
            }).setNegativeButton("Cancelar",null).show();
        });
    }
    void addListButton(Pick p,LinearLayout line,TextView notice){
        TextView btn=label(14,"+  Listas");
        btn.setGravity(Gravity.CENTER);btn.setFocusable(true);btn.setTextColor(Color.WHITE);
        glass(btn,15,false,true);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(px(150),px(53));lp.rightMargin=px(14);
        line.addView(btn,lp);choices.add(btn);
        btn.setOnFocusChangeListener((v,on)->{
            if(on){choice=choices.indexOf(v);notice.setText("Crie uma lista ou escolha onde salvar este título.");}
            glass(btn,15,on,true);btn.setTextColor(on?0xff091525:Color.WHITE);
        });
        btn.setOnClickListener(v->{if(!leaving&&progress>.85f)chooseList(p);});
    }
    void addWatchedButton(Pick p,LinearLayout line,TextView notice){
        String key=historyKey(),id=contentId(p);
        TextView btn=label(14,prefs.getStringSet(key,Collections.emptySet()).contains(id)?"✓  Assistido":"Já assisti");
        btn.setGravity(Gravity.CENTER);btn.setFocusable(true);btn.setTextColor(Color.WHITE);
        glass(btn,15,false,true);
        line.addView(btn,new LinearLayout.LayoutParams(px(150),px(53)));choices.add(btn);
        btn.setOnFocusChangeListener((v,on)->{
            if(on){choice=choices.indexOf(v);notice.setText("Use esta marcação para ajustar as sugestões do seu perfil.");}
            glass(btn,15,on,true);btn.setTextColor(on?0xff091525:Color.WHITE);
        });
        btn.setOnClickListener(v->{
            if(!key.equals(historyKey())||leaving||progress<.85f)return;
            Set<String> saved=new HashSet<>(prefs.getStringSet(key,Collections.emptySet()));
            boolean mark=saved.add(id);if(!mark)saved.remove(id);
            prefs.edit().putStringSet(key,saved).apply();invalidateRows();
            btn.setText(mark?"✓  Assistido":"Já assisti");
            notice.setText(mark?"Salvo. Vamos sugerir títulos parecidos.":"Marcação removida.");
        });
    }


    static java.lang.ref.WeakReference<MainActivity> resumed=new java.lang.ref.WeakReference<>(null);
    static class HomePress {
        boolean consumed;
        int device;
        boolean filter(int id,boolean down,int repeat,boolean inVibe){
            if(down&&repeat==0){device=id;consumed=inVibe;}
            if(!consumed||device!=id)return false;
            if(!down)consumed=false;
            return true;
        }
    }
    static boolean filterConnected;
    public static final class HomeControl extends android.accessibilityservice.AccessibilityService {
        private final HomePress press=new HomePress();
        @Override public void onAccessibilityEvent(android.view.accessibility.AccessibilityEvent e){}
        @Override public void onInterrupt(){press.consumed=false;}
        @Override protected void onServiceConnected(){
            super.onServiceConnected();
            android.accessibilityservice.AccessibilityServiceInfo info=getServiceInfo();
            if(info!=null){
                info.flags|=android.accessibilityservice.AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
                setServiceInfo(info);
            }
            filterConnected=info!=null;
            android.util.Log.i("VibeNav","Home control connected="+filterConnected);
        }
        @Override public boolean onUnbind(Intent intent){
            filterConnected=false;return super.onUnbind(intent);
        }
        @Override protected boolean onKeyEvent(KeyEvent e){
            MainActivity screen=resumed.get();
            if(screen!=null&&screen.testStep!=0&&screen.hasWindowFocus()&&e.getAction()==KeyEvent.ACTION_DOWN&&e.getRepeatCount()==0){
                if(e.getKeyCode()==KeyEvent.KEYCODE_HOME||e.getKeyCode()==KeyEvent.KEYCODE_BACK||remoteCandidate(e.getKeyCode(),e.getScanCode()))
                    android.util.Log.i("VibeTest","filter navigation="+e.getKeyCode()+" scan="+e.getScanCode());
                if(!screen.mappedHome(e)&&screen.tryRemoteKey(e))return true;
            }
            if(e.getKeyCode()!=KeyEvent.KEYCODE_HOME){
                MainActivity target=resumed.get();
                if(target==null||!target.foreground||!target.mappedHome(e))return false;
            }
            int action=e.getAction();
            if(action!=KeyEvent.ACTION_DOWN&&action!=KeyEvent.ACTION_UP)return false;
            MainActivity a=resumed.get();
            boolean ours=a!=null&&a.foreground&&!a.isFinishing()&&!a.isDestroyed()&&a.window!=null
                &&(a.hasWindowFocus()||(a.currentDialog!=null&&a.currentDialog.isShowing()
                    &&a.currentDialog.getWindow()!=null&&a.currentDialog.getWindow().getDecorView().hasWindowFocus()));
            if(!press.filter(e.getDeviceId(),action==KeyEvent.ACTION_DOWN,e.getRepeatCount(),ours))return false;
            if(action==KeyEvent.ACTION_DOWN&&e.getRepeatCount()==0&&ours)
                a.root.post(()->{if(a.foreground&&!a.isDestroyed())a.resetHome("remote-home");});
            return true;
        }
    }
    boolean pendingHome,registeredHome;
    final BroadcastReceiver homeReceiver=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent intent){
            if(!Intent.ACTION_CLOSE_SYSTEM_DIALOGS.equals(intent.getAction()))return;
            if(!"homekey".equals(intent.getStringExtra("reason")))return;
            android.util.Log.i("VibeNav","home signal foreground="+foreground);
            if(foreground)resetHome("system-home");
            else pendingHome=true;
        }
    };
    boolean registeredPackages;
    final BroadcastReceiver packageReceiver=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent intent){
            if(isDestroyed())return;
            lastAppScan=0L;needsRefresh=true;homeDirty=true;
            if(foreground&&detail==null&&extraPage==null&&root!=null)deferRefresh();
        }
    };
    void observeHome(){
        IntentFilter filter=new IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS);
        try{
            if(Build.VERSION.SDK_INT>=33)registerReceiver(homeReceiver,filter,Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(homeReceiver,filter);
            registeredHome=true;
        }catch(RuntimeException e){android.util.Log.i("VibeNav","home broadcast unavailable");}
        IntentFilter pkgFilter=new IntentFilter();
        pkgFilter.addAction(Intent.ACTION_PACKAGE_ADDED);
        pkgFilter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pkgFilter.addAction(Intent.ACTION_PACKAGE_REPLACED);
        pkgFilter.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pkgFilter.addDataScheme("package");
        try{
            if(Build.VERSION.SDK_INT>=33)registerReceiver(packageReceiver,pkgFilter,Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(packageReceiver,pkgFilter);
            registeredPackages=true;
        }catch(RuntimeException e){android.util.Log.i("VibeNav","package broadcast unavailable");}
    }
    String signature="";
    boolean sameApps(List<ResolveInfo> apps){
        if(apps.size()!=tiles.size())return false;
        for(int i=0;i<apps.size();i++)if(!apps.get(i).activityInfo.packageName.equals(tiles.get(i).getTag()))return false;
        return true;
    }
    Set<String> hiddenApps(){return new HashSet<>(prefs.getStringSet(profileKey()+".hidden",Collections.emptySet()));}
    void saveHidden(Set<String> values){
        signature="";lastAppScan=0L;homeDirty=true;needsRefresh=true;
        prefs.edit().putStringSet(profileKey()+".hidden",values).apply();apps();
    }
    void manageHidden(){
        Set<String> hidden=hiddenApps();
        if(hidden.isEmpty()){Toast.makeText(this,"Nenhum aplicativo oculto",Toast.LENGTH_SHORT).show();return;}
        List<String> ids=new ArrayList<>(hidden);
        String[] names=new String[ids.size()+1];names[0]="Mostrar todos";
        PackageManager pm=getPackageManager();
        for(int i=0;i<ids.size();i++){
            String id=ids.get(i);
            try{names[i+1]=pm.getApplicationLabel(pm.getApplicationInfo(id,0)).toString();}
            catch(Exception e){names[i+1]=id;}
        }
        dialog("Reexibir aplicativos",names,i->{
            if(i==0){
                hidden.clear();
                saveHidden(hidden);
                message("Todos os aplicativos voltaram para a página Início.");
            }else{
                hidden.remove(ids.get(i-1));
                saveHidden(hidden);
                message(names[i]+" voltou para a página Início.");
            }
        });
    }
    static class SavedGrid {
        FrameLayout grid;
        List<Shelf> rows;
        List<TextView> labels;
        String key,viewer;
        int y,focused;
    }
    int focusedShelf;
    final SavedGrid[] savedGrid=new SavedGrid[3];
    boolean changedDuringDetails,needsRefresh,homeDirty;
    void invalidateRows(){
        savedGrid[1]=savedGrid[2]=null;
        if(detail!=null)changedDuringDetails=true;
        homeDirty=true;
    }
    final Runnable refreshLater=()->{
        if(foreground&&this.detail==null&&beforeMove==null&&!isDestroyed())apps();
    };
    void deferRefresh(){
        needsRefresh=true;root.removeCallbacks(refreshLater);root.postDelayed(refreshLater,160);
    }
    void retainGrid(){
        if(changedDuringDetails||mode==0||mode!=shownPage||contentGrid==null||shelves.isEmpty()||needsRefresh)return;
        SavedGrid snap=new SavedGrid();snap.grid=contentGrid;
        snap.rows=new ArrayList<>(shelves);snap.labels=new ArrayList<>(shelfLabels);
        snap.viewer=historyKey();snap.key=rendered;snap.y=window.getScrollY();snap.focused=focusedShelf;
        for(Shelf r:shelves)if(r.motion!=null)r.motion.cancel();
        savedGrid[mode]=snap;
    }
    boolean reuseGrid(boolean back){
        SavedGrid snap=savedGrid[mode];savedGrid[mode]=null;
        if(snap==null||!snap.viewer.equals(historyKey()))return false;
        if(contentGrid!=null)window.removeView(contentGrid);
        contentGrid=snap.grid;shownPage=mode;rendered=snap.key;
        shelves.clear();shelves.addAll(snap.rows);
        shelfLabels.clear();shelfLabels.addAll(snap.labels);
        add(window,contentGrid,0,px(90),w,contentGrid.getLayoutParams().height);
        focusedShelf=back?Math.max(0,Math.min(snap.focused,shelves.size()-1)):0;
        window.scrollTo(0,back?snap.y:0);catalogColors();
        if(!shelves.isEmpty())warmShelf(shelves.get(focusedShelf));
        for(int i=0;i<Math.min(2,shelves.size());i++)warmShelf(shelves.get(i));
        return true;
    }
    @Override public void onTrimMemory(int level){
        super.onTrimMemory(level);
        if((level>=10&&level<20)||level>=60){savedGrid[1]=savedGrid[2]=null;posters.evictAll();}
    }
    Taste lastTaste=new Taste();
    String tasteOwner="",rendered="";
    final ExecutorService catalogWorker=Executors.newSingleThreadExecutor();
    volatile int rowGeneration;
    boolean rowWorkerBusy,rowRefreshQueued;
    int rowBuildPage=-1;
    String rowBuildViewer="";
    List<Shelf> quickRows(List<Pick> source,int page){
        ArrayList<Pick> items=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        for(Pick p:source){
            if(p.kind!=page)continue;
            String id=contentId(p);
            if(!seen.add(id))continue;
            items.add(p);
            if(items.size()>=28)break;
        }
        ArrayList<Shelf> rows=new ArrayList<>();
        if(items.isEmpty())return rows;
        Shelf first=new Shelf("Sugestões para você","");
        first.items.addAll(items.subList(0,Math.min(14,items.size())));
        rows.add(first);
        if(items.size()>14){
            Shelf second=new Shelf(page==1?"Mais filmes":"Mais séries","");
            second.items.addAll(items.subList(14,items.size()));
            rows.add(second);
        }
        return rows;
    }
    void showCached(){
        if(mode==0||detail!=null)return;
        String viewer=historyKey();
        int page=mode;
        List<Pick> source=searchIndex;
        List<Pick> pool=source.isEmpty()?initialCatalog():source;
        Taste taste=viewer.equals(tasteOwner)?lastTaste:new Taste();
        boolean pageChanged=shownPage!=page;
        if(pageChanged){
            if(scroll!=null)scroll.cancel();
            for(Shelf r:shelves)if(r.motion!=null)r.motion.cancel();
            if(contentGrid!=null)window.removeView(contentGrid);
            shelves.clear();shelfLabels.clear();rendered="";
            List<Shelf> instant=quickRows(pool,page);
            FrameLayout grid=new FrameLayout(this);
            focusedShelf=0;
            int total;
            if(!instant.isEmpty()){
                total=renderRows(grid,instant);
            }else{
                add(grid,label(14,"Carregando sugestões…"),w/20,0,w-w/10,px(30));
                total=px(50);
            }
            window.scrollTo(0,0);
            contentGrid=grid;shownPage=page;
            add(window,grid,0,px(90),w,total);
            grid.setVisibility(View.VISIBLE);
            window.requestLayout();
        }
        // Coalesce refreshes on the same page instead of cancelling the in-flight worker repeatedly.
        if(rowWorkerBusy&&rowBuildPage==page&&viewer.equals(rowBuildViewer)){
            rowRefreshQueued=true;
            return;
        }
        int ticket=++rowGeneration;
        rowWorkerBusy=true;rowRefreshQueued=false;rowBuildPage=page;rowBuildViewer=viewer;
        rowWorker.execute(()->{
            try {
            if(ticket!=rowGeneration)return;
            List<Shelf> rows=sections(pool,page,taste,orbCalendar().get(Calendar.DAY_OF_YEAR),viewer);
            runOnUiThread(()->{
                if(ticket!=rowGeneration)return;
                rowWorkerBusy=false;
                boolean rerun=rowRefreshQueued;rowRefreshQueued=false;
                if(mode!=page||isDestroyed()||!viewer.equals(historyKey()))return;
                if(detail!=null){needsRefresh=true;return;}
                showRows(rows,viewer);
                if(rerun&&!isDestroyed()&&mode==page&&detail==null)showCached();
            });
            } catch(RuntimeException e){
                android.util.Log.e("VibeCatalog","Shelf indexing failed",e);
                runOnUiThread(()->{if(ticket==rowGeneration){rowWorkerBusy=false;rowRefreshQueued=false;}});
            }
        });
    }
    void showRows(List<Shelf> rows,String viewer){
        StringBuilder key=new StringBuilder(viewer).append('/').append(mode);
        for(Shelf r:rows){
            key.append("\n").append(r.name).append(":").append(r.hint);
            for(Pick item:r.items)key.append("|").append(item.url).append("#").append(item.title).append("#").append(item.pkg).append("#").append(item.unconfirmed);
        }
        if(shownPage==mode&&contentGrid!=null&&rendered.equals(key.toString())){
            contentGrid.setVisibility(View.VISIBLE);return;
        }
        if(mode==0||detail!=null){needsRefresh=true;return;}
        Shelf old=locate(getCurrentFocus());
        String id=old==null?null:contentId(old.items.get(old.col));
        if(scroll!=null)scroll.cancel();
        for(Shelf r:shelves)if(r.motion!=null)r.motion.cancel();
        shelves.clear();shelfLabels.clear();
        FrameLayout grid=new FrameLayout(this);
        focusedShelf=0;int total=renderRows(grid,rows);
        if(old!=null)tabs[mode].requestFocus();
        if(contentGrid!=null)window.removeView(contentGrid);
        window.scrollTo(0,0);
        contentGrid=grid;shownPage=mode;rendered=key.toString();
        add(window,grid,0,px(90),w,total);
        grid.setVisibility(View.VISIBLE);window.requestLayout();window.invalidate();
        android.util.Log.i("VibeCatalog","page="+mode+" rows="+shelves.size()+" height="+total);
        if(old!=null){
            for(Shelf r:shelves)if(old.name.equals(r.name))for(int i=0;i<r.items.size();i++)
                if(contentId(r.items.get(i)).equals(id)){ensureShelfCells(r,i+8);r.cells.get(i).requestFocus();return;}
            enterShelf();
        }
    }
    static final String YT="com.google.android.youtube.tv",YT_PHONE="com.google.android.youtube",YT_FIRE="com.amazon.firetv.youtube";
    static String clipId(String value){
        if(value==null)return "";
        java.util.regex.Matcher m=java.util.regex.Pattern.compile(
            "(?:[?&#]v=|[?&#]video_id=|youtu\\.be/|/shorts/|/embed/|/vi(?:_webp)?/|vnd\\.youtube:(?://)?)([a-zA-Z0-9_-]{11})(?=$|[/?&#;])").matcher(value);
        return m.find()?m.group(1):"";
    }
    static final String YOUTUBE_SCOPE="oauth2:https://www.googleapis.com/auth/youtube.readonly";
    static final long VIDEO_TTL=3600000L;
    volatile long nextVideos=0;
    volatile String ytSessionToken="",ytSessionOwner="";
    JSONObject youtubeApi(String path,String token)throws Exception{
        HttpURLConnection c=(HttpURLConnection)new URL("https://youtube.googleapis.com/youtube/v3/"+path).openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(5000);c.setReadTimeout(7000);c.setRequestProperty("Authorization","Bearer "+token);
        try{
            int status=c.getResponseCode();
            if(status!=200){
                String reason="";
                try(InputStream err=c.getErrorStream()){
                    if(err!=null){
                        byte[] bytes=new byte[8192];int n=0,k;
                        while(n<bytes.length&&(k=err.read(bytes,n,bytes.length-n))>0)n+=k;
                        JSONObject detail=new JSONObject(new String(bytes,0,n,StandardCharsets.UTF_8)).getJSONObject("error");
                        JSONArray errors=detail.optJSONArray("errors");
                        if(errors!=null&&errors.length()>0)reason=errors.getJSONObject(0).optString("reason","");
                    }
                }catch(Exception ignored){}
                throw new VideoHttp(status,reason);
            }
            try(Reader r=new InputStreamReader(c.getInputStream(),StandardCharsets.UTF_8)){StringBuilder b=new StringBuilder();char[] buf=new char[4096];int n;while((n=r.read(buf))!=-1){if(b.length()+n>2000000)throw new IOException();b.append(buf,0,n);}return new JSONObject(b.toString());}}finally{c.disconnect();}
    }
    List<Clip> subscriptionVideos(String token)throws Exception{
        ArrayList<Clip> out=new ArrayList<>();Set<String> seen=new HashSet<>();
        JSONArray subs=youtubeApi("subscriptions?part=snippet&mine=true&maxResults=20&order=relevance",token).optJSONArray("items");
        if(subs==null)return out;Exception failure=null;
        for(int i=0;i<Math.min(6,subs.length());i++){
            JSONObject sn=subs.getJSONObject(i).optJSONObject("snippet");if(sn==null)continue;
            JSONObject resource=sn.optJSONObject("resourceId");if(resource==null)continue;String channel=resource.optString("channelId");if(!channel.matches("UC[a-zA-Z0-9_-]{22}"))continue;
            try{JSONArray a=youtubeApi("activities?part=snippet,contentDetails&maxResults=5&channelId="+channel,token).optJSONArray("items");if(a==null)continue;
                for(int j=0;j<a.length();j++){JSONObject v=a.getJSONObject(j),d=v.optJSONObject("contentDetails"),meta=v.optJSONObject("snippet");if(d==null||meta==null)continue;JSONObject upload=d.optJSONObject("upload");if(upload==null)continue;String id=upload.optString("videoId"),title=meta.optString("title");if(id.matches("[a-zA-Z0-9_-]{11}")&&!title.isEmpty()&&seen.add(id))out.add(new Clip(id,title,meta.optString("channelTitle"),""));}
            }catch(Exception e){
                if(e instanceof VideoHttp&&((VideoHttp)e).status==401)throw e;
                failure=e;
            }
        }
        if(out.isEmpty()&&failure!=null)throw failure;
        return out;
    }
    String videoCacheKey(String owner){return "yt27."+UUID.nameUUIDFromBytes(owner.getBytes(StandardCharsets.UTF_8));}
    static final class VideoHttp extends IOException{
        final int status;final String reason;
        VideoHttp(int code,String value){status=code;reason=value.matches("[A-Za-z0-9_]{1,64}")?value:"";}
    }
    static String videoError(int code,String reason){
        if(code==401)return "Sessão expirada. Autorize as inscrições novamente.";
        if(code==429||"quotaExceeded".equals(reason)||"dailyLimitExceeded".equals(reason))return "Limite de consultas do YouTube atingido. Tente mais tarde.";
        if("accessNotConfigured".equals(reason)||"serviceDisabled".equals(reason))return "A API do YouTube precisa ser habilitada no projeto Google do OrbTV.";
        if("youtubeSignupRequired".equals(reason))return "A conta selecionada precisa de um canal do YouTube.";
        if(code==403)return "Google recusou o acesso às inscrições (403). Confira a autorização do OrbTV.";
        if(code>=500)return "O YouTube não respondeu normalmente. Tente mais tarde.";
        return "Consulta ao YouTube falhou (HTTP "+code+").";
    }
    final ExecutorService videoWorker=Executors.newSingleThreadExecutor();
    volatile int videoGeneration;
    volatile boolean videoBusy;
    JSONObject googleForm(String endpoint,String... pairs)throws Exception{
        StringBuilder form=new StringBuilder();
        for(int i=0;i<pairs.length;i+=2){
            if(i>0)form.append('&');
            form.append(pairs[i]).append('=').append(URLEncoder.encode(pairs[i+1],"UTF-8"));
        }
        HttpURLConnection c=(HttpURLConnection)new URL("https://oauth2.googleapis.com/"+endpoint).openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(7000);c.setReadTimeout(12000);
        c.setRequestMethod("POST");c.setDoOutput(true);
        c.setRequestProperty("Content-Type","application/x-www-form-urlencoded");
        try{
            try(OutputStream o=c.getOutputStream()){o.write(form.toString().getBytes(StandardCharsets.UTF_8));}
            int status=c.getResponseCode();
            try(InputStream in=status==200?c.getInputStream():c.getErrorStream()){
                if(in==null)throw new IOException();
                ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] buf=new byte[2048];int n;
                while((n=in.read(buf))!=-1){if(b.size()+n>65536)throw new IOException();b.write(buf,0,n);}
                return new JSONObject(b.toString("UTF-8"));
            }
        }finally{c.disconnect();}
    }
    AlertDialog pairing;
    void configureYoutube(String owner){
        LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(px(18),0,px(18),0);
        EditText id=new EditText(this),secret=new EditText(this);
        id.setHint("ID do cliente OAuth de TV");secret.setHint("Chave secreta do cliente");secret.setInputType(129);
        for(EditText e:new EditText[]{id,secret}){
            e.setSingleLine(true);e.setTextColor(night?Color.WHITE:Color.BLACK);e.setHintTextColor(night?0xffcccccc:0xff555555);
            form.addView(e);
        }
        builder("Configurar YouTube").setMessage("Use o cliente do OrbTV para TVs criado no Google Cloud. Não digite a senha da conta Google.").setView(form)
            .setNegativeButton("Cancelar",null).setPositiveButton("Conectar",(d,i)->{
                String client=id.getText().toString().trim(),key=secret.getText().toString().trim();
                if(!client.endsWith(".apps.googleusercontent.com")||key.isEmpty()){message("Confira os dados do cliente OAuth para TV.");return;}
                if(!owner.equals(account))return;
                try{
                    prefs.edit().putString("ytClient52",iptvSeal(new JSONObject().put("id",client).put("secret",key).toString())).apply();
                    startPairing(owner,false);
                }catch(Exception e){message("Não foi possível salvar o cliente protegido na TV.");}
            }).show();
    }
    boolean samePair(String owner,int gen){return !isDestroyed()&&gen==videoGeneration&&owner.equals(account);}
    void startPairing(String owner,boolean renew){
        if(!prefs.contains("ytClient52")){if(!renew)configureYoutube(owner);return;}
        if(videoBusy||!owner.equals(account)||isDestroyed())return;
        int gen=++videoGeneration;videoBusy=true;
        String key=videoCacheKey(owner),saved=key+".oauth52";
        if(!renew)message("Solicitando código ao Google…");
        videoWorker.execute(()->{
            String failure="Não foi possível consultar o Google. Verifique a rede.";
            try{
                JSONObject client=readProtected("ytClient52");
                String id=client.getString("id"),secret=client.getString("secret");
                JSONObject result;
                if(renew){
                    String refresh=readProtected(saved).getString("refresh");
                    result=googleForm("token","client_id",id,"client_secret",secret,"refresh_token",refresh,"grant_type","refresh_token");
                }else{
                    JSONObject code=googleForm("device/code","client_id",id,"scope",YOUTUBE_SCOPE.substring(7));
                    if(code.has("error")){failure="Google recusou o cliente. Confira o tipo TV e o escopo YouTube.";throw new IOException();}
                    String url=code.getString("verification_url"),userCode=code.getString("user_code"),device=code.getString("device_code");
                    int interval=Math.max(5,code.optInt("interval",5));
                    long end=android.os.SystemClock.elapsedRealtime()+code.getLong("expires_in")*1000L;
                    runOnUiThread(()->{
                        if(!samePair(owner,gen))return;
                        pairing=builder("Conectar YouTube").setMessage("No celular, acesse "+url+" e informe o código\n\n"+userCode+"\n\nConfirme a conta que deseja vincular a este perfil.")
                            .setNegativeButton("Cancelar",(d,i)->cancelPair(gen)).setOnCancelListener(d->cancelPair(gen)).show();
                    });
                    while(true){
                        Thread.sleep(interval*1000L);
                        if(!samePair(owner,gen))return;
                        if(android.os.SystemClock.elapsedRealtime()>=end){failure="Código expirado. Solicite outro código.";throw new IOException();}
                        result=googleForm("token","client_id",id,"client_secret",secret,"device_code",device,"grant_type","urn:ietf:params:oauth:grant-type:device_code");
                        String reason=result.optString("error","");
                        if(reason.equals("authorization_pending"))continue;
                        if(reason.equals("slow_down")){interval+=5;continue;}
                        break;
                    }
                }
                if(result.has("error")){
                    String reason=result.optString("error");
                    failure=reason.equals("access_denied")?"Acesso recusado pelo Google.":reason.equals("expired_token")?"Código expirado. Solicite outro.":"Vínculo inválido. Conecte novamente por código.";
                    if(renew&&reason.equals("invalid_grant"))runOnUiThread(()->{if(samePair(owner,gen))prefs.edit().remove(saved).apply();});
                    throw new IOException();
                }
                String access=result.getString("access_token"),refresh=result.optString("refresh_token","");
                String sealed=refresh.isEmpty()?"":iptvSeal(new JSONObject().put("refresh",refresh).toString());
                runOnUiThread(()->{
                    if(!samePair(owner,gen))return;
                    finishPair();ytSessionOwner=owner;ytSessionToken=access;
                    SharedPreferences.Editor edit=prefs.edit().putBoolean(key+".enabled",true);
                    if(!renew)edit.remove(saved).remove(key).remove(key+".time");
                    if(!sealed.isEmpty())edit.putString(saved,sealed);
                    edit.apply();if(!renew)updateVideoRow();requestVideos(owner,!renew);
                });
            }catch(Exception e){
                String msg=failure;
                runOnUiThread(()->{if(samePair(owner,gen)){finishPair();nextVideos=System.currentTimeMillis()+VIDEO_TTL;if(!renew)message(msg);}});
            }
        });
    }
    void finishPair(){videoBusy=false;if(pairing!=null){pairing.dismiss();pairing=null;}}
    void cancelPair(int gen){if(gen==videoGeneration){videoGeneration++;videoBusy=false;pairing=null;}}
    void autoVideos(String owner){
        if(prefs.contains(videoCacheKey(owner)+".oauth52"))startPairing(owner,true);
        else requestVideos(owner,false);
    }
    // Independent of the catalog, account authorization and the IPTV worker.
    final ExecutorService localSync=Executors.newSingleThreadExecutor();
    final ExecutorService localRank=Executors.newSingleThreadExecutor();
    final ExecutorService feedPool=Executors.newFixedThreadPool(3);
    List<Clip> localRow=VideoFeed.starter;
    int rankSerial;
    volatile int localEpoch;
    volatile boolean localBusy;
    long nextLocal;
    String importOwner;
    SharedPreferences localPrefs(String owner){return getSharedPreferences(videoCacheKey(owner)+".local53",MODE_PRIVATE);}
    Set<String> videoSet(SharedPreferences p,String key){return new LinkedHashSet<>(p.getStringSet(key,Collections.emptySet()));}
    void initVideos(){
        localEpoch++;localBusy=false;nextLocal=0;localRow=VideoFeed.starter;
        if(videoCards.size()==4){videos=localRow;videoStart=0;bindVideos();}
        updateVideoRow();
    }
    void updateVideoRow(){
        if(isDestroyed())return;
        String owner=account;int serial=++rankSerial;
        localRank.execute(()->{
            SharedPreferences p=localPrefs(owner);
            List<Clip> ranked=VideoFeed.rank(VideoFeed.decode(p.getString("tv","")),remoteYoutube(owner),
                VideoFeed.decode(p.getString("public","")),VideoFeed.decode(p.getString("history","")),
                videoSet(p,"channels"),videoSet(p,"interests"));
            runOnUiThread(()->{
                if(isDestroyed()||serial!=rankSerial||!account.equals(owner))return;
                localRow=ranked;
                if(videoCards.size()!=4||videoPkg.isEmpty())return;
                // Keep the selected card in place while a background update finishes.
                int focus=videoCards.indexOf(getCurrentFocus());
                if(focus>=0&&foreground){
                    int at=videoStart+focus;Clip current=videos.get(at);
                    for(int i=0;i<ranked.size();i++)if(ranked.get(i).id.equals(current.id)){Collections.swap(ranked,i,at);break;}
                    ranked.set(at,current);
                }else videoStart=0;
                videos=ranked;bindVideos();
            });
        });
    }
    void rememberVideo(Clip item){
        SharedPreferences p=localPrefs(account);
        List<Clip> old=VideoFeed.decode(p.getString("history",""));
        p.edit().putString("history",VideoFeed.encode(VideoFeed.remember(old,item))).apply();
        updateVideoRow();
    }
    void syncLocal(boolean manual){
        long now=System.currentTimeMillis();
        if(isDestroyed()||(!manual&&(videoPkg.isEmpty()||now<nextLocal)))return;
        if(localBusy){if(manual)message("Os vídeos já estão sendo atualizados.");return;}
        final String owner=account;int epoch=localEpoch;
        localBusy=true;
        if(manual)message("Atualizando vídeos da TV e dos canais…");
        localSync.execute(()->{
            SharedPreferences p=localPrefs(owner);
            long due=p.getLong("next",0);
            if(!manual&&due>now&&due<=now+VIDEO_TTL){
                runOnUiThread(()->{if(epoch==localEpoch){localBusy=false;nextLocal=due;}});return;
            }
            List<Clip> tv=Collections.emptyList(),fresh=new ArrayList<>();
            Set<String> sources=new LinkedHashSet<>();
            List<String> channels=new ArrayList<>(videoSet(p,"channels"));Collections.sort(channels);
            int offset=Math.max(0,p.getInt("cursor",0));
            int count=Math.min(channels.size(),8);
            for(int i=0;i<count;i++)sources.add(channels.get((offset+i)%channels.size()));
            sources.addAll(VideoFeed.topics.keySet());
            List<Future<List<Clip>>> jobs=new ArrayList<>();
            int successes=0;
            try{
                for(String cid:sources){
                    if(epoch!=localEpoch)return;
                    jobs.add(feedPool.submit(()->VideoFeed.fetch(cid)));
                }
                tv=tvVideos();
                long until=android.os.SystemClock.elapsedRealtime()+16000;
                for(Future<List<Clip>> job:jobs){
                    if(epoch!=localEpoch)return;
                    try{
                        List<Clip> part=job.get(Math.max(0,until-android.os.SystemClock.elapsedRealtime()),TimeUnit.MILLISECONDS);
                        if(!part.isEmpty()){fresh.addAll(part);successes++;}
                    }catch(ExecutionException|TimeoutException ignored){}
                }
            }catch(InterruptedException e){Thread.currentThread().interrupt();}
            catch(RuntimeException e){android.util.Log.i("VibeVideos","local="+e.getClass().getSimpleName());}
            finally{for(Future<?> job:jobs)job.cancel(true);}
            if(epoch!=localEpoch)return;
            long stamp=System.currentTimeMillis();
            long next=stamp+(successes==0?300000L:VIDEO_TTL);
            Set<String> refreshed=new HashSet<>();for(Clip v:fresh)refreshed.add(v.cid);
            int received=fresh.size();
            for(Clip old:VideoFeed.decode(p.getString("public",""))){
                if(fresh.size()>=192)break;
                if(!refreshed.contains(old.cid)&&(channels.contains(old.cid)||VideoFeed.topics.containsKey(old.cid)))fresh.add(old);
            }
            String publicData=VideoFeed.encode(fresh),tvData=VideoFeed.encode(tv);
            String result=successes==0&&tv.isEmpty()?"Sem resposta dos canais e da TV. Mantivemos as sugestões salvas.":
                received+" vídeos de "+successes+" canais públicos · "+tv.size()+" da TV.";
            int matched=0;
            for(String cid:channels)if(refreshed.contains(cid))matched++;
            final String summary=count==0?result:result+" Meus canais · "+matched+" de "+count+" neste lote.";
            int cursor=channels.isEmpty()?0:(offset+count)%channels.size();
            android.util.Log.i("VibeVideos","public="+received+" channels="+successes+" followed="+matched+" tv="+tv.size());
            runOnUiThread(()->{
                if(isDestroyed()||epoch!=localEpoch||!account.equals(owner))return;
                localBusy=false;nextLocal=next;
                SharedPreferences.Editor edit=p.edit().putLong("next",next).putString("public",publicData);
                if(received>0)edit.putInt("cursor",cursor);
                if(!tvData.isEmpty())edit.putString("tv",tvData).putLong("tvTime",stamp);
                else if(stamp-p.getLong("tvTime",0)>86400000L)edit.remove("tv");
                edit.apply();updateVideoRow();
                if(manual&&foreground)message(summary);
            });
        });
    }
    void youtubeMenu(){
        String owner=account;SharedPreferences p=localPrefs(owner);
        dialog("YouTube",new String[]{"Atualizar vídeos","Meus interesses","Meus canais","Limpar histórico do OrbTV","Conta do YouTube (opcional)"},i->{
            if(!owner.equals(account))return;
            switch(i){
                case 0:
                    syncLocal(true);
                    if(!owner.isEmpty()&&prefs.getBoolean(videoCacheKey(owner)+".enabled",false)&&!videoBusy){
                        if(owner.equals(ytSessionOwner)&&!ytSessionToken.isEmpty())requestVideos(owner,true);
                        else if(prefs.contains(videoCacheKey(owner)+".oauth52"))startPairing(owner,true);
                    }
                    break;
                case 1:
                    String[] labels=new TreeSet<>(VideoFeed.topics.values()).toArray(new String[0]);
                    Set<String> chosen=videoSet(p,"interests");boolean[] checked=new boolean[labels.length];
                    for(int k=0;k<labels.length;k++)checked[k]=chosen.contains(labels[k]);
                    builder("Meus interesses").setMultiChoiceItems(labels,checked,(d,j,yes)->{
                        if(yes)chosen.add(labels[j]);else chosen.remove(labels[j]);
                    }).setPositiveButton("Salvar",(d,j)->{
                        if(owner.equals(account)){p.edit().putStringSet("interests",chosen).apply();updateVideoRow();}
                    }).setNegativeButton("Cancelar",null).show();break;
                case 2: channelMenu(owner);break;
                case 3:
                    builder("Limpar histórico do OrbTV?").setMessage("Remove deste perfil os vídeos abertos pelo launcher. Seus canais e interesses serão mantidos.")
                        .setPositiveButton("Limpar",(d,j)->{if(owner.equals(account)){p.edit().remove("history").apply();updateVideoRow();message("Histórico local removido.");}})
                        .setNegativeButton("Cancelar",null).show();break;
                case 4: youtubeAccountMenu();break;
            }
        });
    }
    void channelMenu(String owner){
        SharedPreferences p=localPrefs(owner);
        List<String> ids=new ArrayList<>(videoSet(p,"channels"));Collections.sort(ids);
        Map<String,String> names=new HashMap<>();
        for(Clip v:VideoFeed.decode(p.getString("public","")))if(!v.channel.isEmpty())names.put(v.cid,v.channel);
        ArrayList<String> menu=new ArrayList<>(Arrays.asList("Adicionar canal","Importar inscrições (.csv)"));
        for(String id:ids)menu.add(names.containsKey(id)?names.get(id):id);
        dialog("Meus canais · "+ids.size(),menu.toArray(new String[0]),i->{
            if(!owner.equals(account))return;
            if(i==0){
                EditText field=new EditText(this);field.setHint("UC… ou youtube.com/channel/UC…");field.setSingleLine(true);
                field.setTextColor(night?Color.WHITE:Color.BLACK);field.setHintTextColor(night?0xffcccccc:0xff555555);
                builder("Adicionar canal").setMessage("Insira o ID do canal ou cole o link com /channel/. O nome @ do canal não contém o ID.")
                    .setView(field).setPositiveButton("Adicionar",(d,j)->addChannels(owner,VideoFeed.channels(field.getText().toString())))
                    .setNegativeButton("Cancelar",null).show();
            }else if(i==1){
                importOwner=owner;
                try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),953);}
                catch(Exception e){try{startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("*/*"),953);}
                    catch(Exception ignored){importOwner=null;message("Esta TV não tem seletor de arquivos. Use Adicionar canal.");}}
            }else{
                builder(menu.get(i)).setMessage("Remover este canal dos favoritos do OrbTV?").setNegativeButton("Cancelar",null)
                    .setPositiveButton("Remover",(d,j)->{
                        if(!owner.equals(account))return;
                        Set<String> set=videoSet(p,"channels");set.remove(ids.get(i-2));saveChannels(p,set,null);
                    }).show();
            }
        });
    }
    void importChannels(Uri uri){
        String owner=importOwner;importOwner=null;
        if(uri==null||owner==null||!owner.equals(account)||!"content".equals(uri.getScheme()))return;
        io.execute(()->{
            try(InputStream in=getContentResolver().openInputStream(uri)){
                Set<String> ids=VideoFeed.channels(VideoFeed.bounded(in,1048576));
                runOnUiThread(()->addChannels(owner,ids));
            }catch(Exception e){runOnUiThread(()->{if(!isDestroyed())message("Não foi possível ler as inscrições. Selecione o CSV de até 1 MB.");});}
        });
    }
    void addChannels(String owner,Set<String> ids){
        if(isDestroyed()||!owner.equals(account))return;
        if(ids.isEmpty()){message("Nenhum ID de canal encontrado. Confira o link ou o CSV de inscrições.");return;}
        SharedPreferences p=localPrefs(owner);Set<String> set=videoSet(p,"channels");int before=set.size();
        String first=null;
        for(String id:ids){
            if(set.size()>=200)break;
            if(set.add(id)&&first==null)first=id;
        }
        if(set.size()==before){message(before==200?"Limite de 200 canais atingido.":"Canal já adicionado.");return;}
        if(set.size()==200)message("Limite de 200 canais atingido.");
        saveChannels(p,set,first);
    }
    void saveChannels(SharedPreferences p,Set<String> channels,String first){
        localEpoch++;localBusy=false;nextLocal=0;
        List<Clip> cache=VideoFeed.decode(p.getString("public",""));
        for(Iterator<Clip> it=cache.iterator();it.hasNext();){
            Clip v=it.next();if(!channels.contains(v.cid)&&!VideoFeed.topics.containsKey(v.cid))it.remove();
        }
        List<String> order=new ArrayList<>(channels);Collections.sort(order);
        p.edit().putStringSet("channels",channels).putString("public",VideoFeed.encode(cache))
            .remove("next").putInt("cursor",Math.max(0,order.indexOf(first))).apply();
        updateVideoRow();syncLocal(first!=null);
    }

    void youtubeAccountMenu(){
        String owner=account,key=videoCacheKey(owner);
        dialog("Conta do YouTube",new String[]{"Autorizar inscrições pela TV","Conectar por código (Google Cloud)","Configurar cliente de TV","Desconectar"},i->{
            if(!owner.equals(account))return;
            if(i==3){
                videoGeneration++;finishPair();ytSessionToken="";ytSessionOwner="";
                prefs.edit().remove(key).remove(key+".source").remove(key+".time").remove(key+".enabled").remove(key+".oauth52").apply();
                nextVideos=0;updateVideoRow();message("Conta desvinculada. As sugestões locais continuam ativas.");return;
            }
            if(owner.isEmpty()){message("Escolha um perfil Google para vincular inscrições. As sugestões locais já estão ativas.");return;}
            if(videoBusy){message("A atualização da conta já está em andamento.");return;}
            if(i==1){startPairing(owner,false);return;}
            if(i==2){configureYoutube(owner);return;}
            builder("Inscrições do YouTube").setMessage("Autorize o acesso para incluir os vídeos das suas inscrições neste perfil.")
                .setNegativeButton("Cancelar",null).setPositiveButton("Autorizar",(d,j)->authorizeVideos(owner)).show();
        });
    }
    void authorizationFailed(String owner,int gen,Exception e){
        if(gen!=videoGeneration||isDestroyed()||!owner.equals(account))return;
        android.util.Log.i("VibeVideos","authorization="+e.getClass().getSimpleName());
        if(e instanceof android.accounts.OperationCanceledException){message("Autorização cancelada.");return;}
        builder("YouTube · acesso não concedido").setMessage("A autorização pela TV falhou ("+e.getClass().getSimpleName()+"). Você pode autorizar pelo celular com um cliente OAuth de TV do OrbTV.")
            .setPositiveButton("Conectar por código",(d,i)->startPairing(owner,false)).setNegativeButton("Fechar",null).show();
    }
    void authorizeVideos(String owner){
        int gen=++videoGeneration;videoBusy=false;
        try{AccountManager.get(this).getAuthToken(new Account(owner,"com.google"),YOUTUBE_SCOPE,null,this,f->{
            if(isDestroyed()||gen!=videoGeneration||!owner.equals(account))return;
            try{
                android.os.Bundle b=f.getResult();
                String token=b.getString(AccountManager.KEY_AUTHTOKEN,"");
                if(token.isEmpty()||!owner.equals(b.getString(AccountManager.KEY_ACCOUNT_NAME,owner)))throw new SecurityException();
                ytSessionToken=token;ytSessionOwner=owner;
                prefs.edit().remove(videoCacheKey(owner)+".oauth52").putBoolean(videoCacheKey(owner)+".enabled",true).apply();
                requestVideos(owner,true);
            }catch(Exception e){authorizationFailed(owner,gen,e);}
        },null);}catch(Exception e){authorizationFailed(owner,gen,e);}
    }
    synchronized void requestVideos(String owner,boolean manual){
        if(videoBusy||isDestroyed()||!owner.equals(account)||!owner.equals(ytSessionOwner)||ytSessionToken.isEmpty())return;
        int gen=videoGeneration;String token=ytSessionToken,key=videoCacheKey(owner);
        videoBusy=true;nextVideos=System.currentTimeMillis()+300000L;
        if(manual)message("Consultando inscrições do YouTube…");
        videoWorker.execute(()->{
            List<Clip> fresh=Collections.emptyList();String error="";boolean expired=false;
            try{fresh=subscriptionVideos(token);}
            catch(VideoHttp e){
                expired=e.status==401;error=videoError(e.status,e.reason);
                android.util.Log.i("VibeVideos","http="+e.status+" reason="+e.reason);
                if(expired&&!prefs.contains(key+".oauth52"))try{AccountManager.get(this).invalidateAuthToken("com.google",token);}catch(Exception ignored){}
            }catch(Exception e){
                error=e instanceof SocketTimeoutException?"Tempo de conexão esgotado.":e instanceof IOException?"Falha de rede ao consultar o YouTube.":"Resposta do YouTube incompatível.";
                android.util.Log.i("VibeVideos","query="+e.getClass().getSimpleName());
            }
            JSONArray records=new JSONArray();
            for(Clip v:fresh)try{records.put(new JSONObject().put("id",v.id).put("title",v.title).put("channel",v.channel).put("duration",v.duration));}catch(Exception ignored){}
            final boolean reset=expired;
            final String result=records.length()>0?records.length()+" vídeos das inscrições atualizados.":error.isEmpty()?"Nenhum vídeo recente nas inscrições.":error;
            android.util.Log.i("VibeVideos","subscriptionVideos="+records.length());
            runOnUiThread(()->{
                if(gen!=videoGeneration||isDestroyed())return;
                videoBusy=false;
                if(!owner.equals(account)||!owner.equals(ytSessionOwner)||!prefs.getBoolean(key+".enabled",false))return;
                if(reset){ytSessionToken="";ytSessionOwner="";}
                long now=System.currentTimeMillis();
                if(records.length()>0){
                    prefs.edit().putString(key,records.toString()).putString(key+".source","subscriptions").putLong(key+".time",now).apply();
                    nextVideos=now+VIDEO_TTL;updateVideoRow();
                    if(manual)message(result);
                }else{
                    nextVideos=now+300000L;
                    if(manual)message(result+" As sugestões locais continuam ativas.");
                }
            });
        });
    }
    List<Clip> remoteYoutube(String owner){
        ArrayList<Clip> out=new ArrayList<>();if(owner.isEmpty())return out;String key=videoCacheKey(owner);
        if(!prefs.getBoolean(key+".enabled",false))return out;
        try{JSONArray a=new JSONArray(prefs.getString(key,"[]"));for(int i=0;i<a.length();i++){JSONObject v=a.getJSONObject(i);out.add(new Clip(v.getString("id"),v.getString("title"),v.optString("channel"),v.optString("duration")));}}catch(Exception ignored){}
        return out;
    }
    void syncVideosIfDue(){
        if(!foreground||mode!=0||videoPkg.isEmpty()||isDestroyed())return;
        syncLocal(false);
        String owner=account,key=videoCacheKey(owner);
        long now=System.currentTimeMillis();
        if(owner.isEmpty()||videoBusy||!prefs.getBoolean(key+".enabled",false)||now<nextVideos)return;
        long last=prefs.getLong(key+".time",0);
        if(last>0&&last<=now&&now-last<VIDEO_TTL){nextVideos=last+VIDEO_TTL;return;}
        nextVideos=now+VIDEO_TTL;autoVideos(owner);
    }
    List<Clip> tvVideos(){
        ArrayList<Clip> out=new ArrayList<>();
        if(Build.VERSION.SDK_INT<26)return out;
        Set<String> ids=new HashSet<>();
        for(String table:new String[]{"preview_program","watch_next_program"}){
            try(Cursor c=getContentResolver().query(Uri.parse("content://android.media.tv/"+table),null,null,null,null)){
                while(c!=null&&out.size()<24&&c.moveToNext()){
                    String owner=clipColumn(c,"package_name");
                    if(!YT.equals(owner)&&!YT_PHONE.equals(owner)&&!YT_FIRE.equals(owner))continue;
                    String title=clipColumn(c,"title").trim();
                    String id="";
                    for(String column:new String[]{"intent_uri","thumbnail_uri","poster_art_uri","preview_video_uri","internal_provider_id","content_id"}){
                        String value=clipColumn(c,column);id=clipId(value);if(id.isEmpty()&&value.contains("%"))id=clipId(Uri.decode(value));
                        if(id.isEmpty()&&(column.equals("content_id")||column.equals("internal_provider_id"))&&value.matches("[a-zA-Z0-9_-]{11}"))id=value;
                        if(!id.isEmpty())break;
                    }
                    if(!title.isEmpty()&&!id.isEmpty()&&ids.add(id))out.add(new Clip(id,title,clipColumn(c,"author"),""));
                }
                android.util.Log.i("VibeVideos",table+" total="+out.size());
            }catch(Exception e){android.util.Log.i("VibeVideos",table+" provider="+e.getClass().getSimpleName());}
        }
        return out;
    }
    static String clipColumn(Cursor c,String name){
        int i=c.getColumnIndex(name);return i<0||c.isNull(i)?"":c.getString(i);
    }
    final ArrayList<FrameLayout> videoCards=new ArrayList<>();
    List<Clip> videos=Collections.emptyList();
    String videoKey="",videoPkg="";
    int videoTop,videoStart;
    TextView videoHeading;
    void playVideo(Clip item){
        String id=item.id;
        if(!foreground||!id.matches("[a-zA-Z0-9_-]{11}"))return;
        android.util.Log.i("VibeVideos","explicit video click");
        for(String pkg:new String[]{videoPkg,YT,YT_FIRE,YT_PHONE}){
            if(pkg.isEmpty())continue;
            for(String uri:new String[]{"https://www.youtube.com/watch?v="+id,"vnd.youtube:"+id})try{
                startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(uri)).setPackage(pkg));
                try{rememberVideo(item);}catch(RuntimeException ignored){}
                return;
            }catch(RuntimeException ignored){}
        }
        message("Não foi possível abrir este vídeo no YouTube.");
    }
    final ExecutorService thumbPool=new ThreadPoolExecutor(2,2,0L,TimeUnit.MILLISECONDS,
        new ArrayBlockingQueue<Runnable>(12),new ThreadPoolExecutor.DiscardOldestPolicy());
    Bitmap videoThumb(String id)throws IOException{
        for(Clip item:VideoFeed.initial)if(item.id.equals(id)){
            try(InputStream in=getAssets().open("youtube/"+id+".jpg")){
                Bitmap cover=scaled(in,320);if(cover!=null)return cover;
            }catch(IOException ignored){}
            break;
        }
        File dir=artDir();dir.mkdirs();
        File file=new File(dir,"yt-"+id+".img");
        if(file.isFile()&&System.currentTimeMillis()-file.lastModified()<7L*86400000){
            Bitmap cover=BitmapFactory.decodeFile(file.getPath());if(cover!=null)return cover;
        }
        HttpURLConnection conn=(HttpURLConnection)new URL("https://i.ytimg.com/vi/"+id+"/mqdefault.jpg").openConnection();
        conn.setConnectTimeout(3000);conn.setReadTimeout(4000);conn.setInstanceFollowRedirects(false);
        Bitmap cover;
        try(InputStream stream=conn.getInputStream()){cover=scaled(stream,320);}finally{conn.disconnect();}
        if(cover!=null){
            try{
                File tmp=File.createTempFile("vyt",".tmp",dir);
                try{
                    try(FileOutputStream out=new FileOutputStream(tmp)){cover.compress(Bitmap.CompressFormat.JPEG,90,out);}
                    tmp.renameTo(file);
                }finally{tmp.delete();}
            }catch(IOException ignored){}
        }
        return cover;
    }
    void clipImage(ImageView image,String id){
        image.setTag(id);image.setImageDrawable(null);
        if(!VideoFeed.VIDEO.matcher(id).matches())return;
        String key="youtube:"+id;
        Bitmap cached=artCache.get(key);
        if(cached!=null){image.setImageBitmap(cached);return;}
        thumbPool.execute(()->{
            try{
                Bitmap thumb=videoThumb(id);
                if(thumb==null)return;
                artCache.put(key,thumb);
                runOnUiThread(()->{if(!isDestroyed()&&id.equals(image.getTag()))image.setImageBitmap(thumb);});
            }catch(Exception ignored){}
        });
    }
    void bindVideos(){
        for(int i=0;i<videoCards.size();i++){
            FrameLayout card=videoCards.get(i);
            Clip item=videos.get(videoStart+i);
            card.setContentDescription(item.title+" · YouTube");
            card.setOnClickListener(v->playVideo(item));
            ((TextView)card.getChildAt(2)).setText(item.title+(item.channel.isEmpty()?"":" · "+item.channel)+(item.duration.isEmpty()?"":" · "+item.duration));
            ImageView img=(ImageView)card.getChildAt(0);
            if(!item.id.equals(img.getTag())||img.getDrawable()==null)clipImage(img,item.id);
        }
    }
    void revealVideos(){
        if(scroll!=null)scroll.cancel();
        int target=px(GRID_Y-TOP)+videoTop;
        if(window.getScrollY()==target)return;
        scroll=ObjectAnimator.ofInt(window,"scrollY",window.getScrollY(),target);
        scroll.setDuration(205);scroll.setInterpolator(new DecelerateInterpolator());scroll.start();
    }
    void buildVideos(FrameLayout grid){
        videoHeading=label(14,"Vídeos em destaque");videoHeading.setTextColor(ink);
        add(grid,videoHeading,w/20,videoTop,w-w/10,px(23));
        int step=(w-w/10+px(14))/4,width=step-px(14),height=px(112);
        int n=Math.min(4,videos.size());
        for(int i=0;i<n;i++){
            FrameLayout card=new FrameLayout(this);videoCards.add(card);
            add(grid,card,w/20+i*step,videoTop+px(29),width,height);
            card.setBackground(box(0xff202431,13,false));card.setClipToOutline(true);
            ImageView img=new ImageView(this);img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            add(card,img,0,0,width,height);
            View fade=new View(this);fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x00000000,0x17000000,0xd8070910,0xfa070911}));
            add(card,fade,0,0,width,height);
            TextView title=label(13,"");title.setTextColor(Color.WHITE);title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setSingleLine(false);title.setMaxLines(2);title.setGravity(Gravity.BOTTOM);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            add(card,title,px(11),px(57),width-px(22),px(44));
            View border=new View(this);add(card,border,0,0,width,height);
            card.setFocusable(true);card.setOnFocusChangeListener((v,on)->{
                border.setBackground(ring(13,on));float z=on?1.035f:1f;
                v.animate().scaleX(z).scaleY(z).setDuration(155).start();
                if(on)revealVideos();
            });
        }
        bindVideos();
    }
    boolean videoMove(View view,int key){
        int pos=videoCards.indexOf(view);
        if(pos<0)return false;
        if(key==19){
            if(cards.isEmpty())weather.requestFocus();else cards.get(Math.min(pos,cards.size()-1)).requestFocus();
        }else if(key==20){
            if(!tiles.isEmpty())tiles.get(Math.min(tiles.size()-1,pos*5/3)).requestFocus();
        }else{
            int delta=key==21?-1:1,next=pos+delta;
            if(next>=0&&next<videoCards.size())videoCards.get(next).requestFocus();
            else if(videoStart+delta>=0&&videoStart+delta+videoCards.size()<=videos.size()){
                videoStart+=delta;bindVideos();
            }
        }
        return true;
    }
    final ExecutorService discoveryWorker=Executors.newSingleThreadExecutor();
    volatile boolean discovering;
    volatile List<Pick> discovered=Collections.emptyList();
    static final int DISCOVERY_PAGES=15;
    String discoveryToken(){
        try{
            JSONObject saved=readProtected("tmdbToken63");
            if(saved!=null){String t=saved.optString("token","").trim();if(!t.isEmpty())return t;}
        }catch(Exception ignored){}
        try(InputStream in=getAssets().open("tmdb-token.txt")){ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] buf=new byte[1024];int n;while((n=in.read(buf))!=-1)b.write(buf,0,n);return b.toString("UTF-8").trim();}catch(Exception e){return "";}
    }
    void tmdbTokenDialog(){
        LinearLayout form=new LinearLayout(this);form.setOrientation(1);form.setPadding(px(20),0,px(20),0);
        EditText input=new EditText(this);
        input.setHint("Cole o Token de leitura da API do TMDB (Bearer)");
        input.setSingleLine(true);
        input.setTextColor(night?0xfff5f7fa:0xff172437);
        input.setHintTextColor(night?0xffb9c5d3:0xff526174);
        input.setBackground(box(night?0xff293947:0xffe4ebf2,12,false));
        input.setPadding(px(14),px(10),px(14),px(10));
        form.addView(input,new LinearLayout.LayoutParams(-1,-2));
        builder("Token do TMDB").setView(form).setPositiveButton("Salvar",(d,b)->{
            String tok=input.getText().toString().trim();
            if(tok.isEmpty()){
                prefs.edit().remove("tmdbToken63").remove("discovery37time").apply();
                message("Token removido.");return;
            }
            try{
                String sealed=iptvSeal(new JSONObject().put("token",tok).toString());
                prefs.edit().putString("tmdbToken63",sealed).remove("discovery37time").remove("discovery37pages").apply();
                message("Token salvo! Atualizando catálogo…");
                discoverCatalog(installed);
            }catch(Exception ex){message("Não foi possível salvar o token neste dispositivo.");}
        }).setNegativeButton("Cancelar",null).show();
    }
    JSONObject discoveryJson(String path,String token)throws Exception{
        HttpURLConnection c=(HttpURLConnection)new URL("https://api.themoviedb.org/3/"+path).openConnection();
        c.setRequestProperty("Authorization","Bearer "+token);c.setConnectTimeout(7000);c.setReadTimeout(10000);
        try(BufferedReader r=new BufferedReader(new InputStreamReader(c.getInputStream(),"UTF-8"))){StringBuilder b=new StringBuilder();String l;while((l=r.readLine())!=null)b.append(l);return new JSONObject(b.toString());}finally{c.disconnect();}
    }
    volatile String discoveryError="";
    volatile int discoveryFound=0;
    void discoverCatalog(Map<String,String> providers){
        if(discovering||providers.isEmpty())return;
        String token=discoveryToken();if(token.isEmpty()){discoveryError="";android.util.Log.i("VibeCatalog","TMDB token vazio — usando apenas catálogo fixo");return;}
        discovering=true;discoveryError="";Map<String,String> copy=new LinkedHashMap<>(providers);
        discoveryWorker.execute(()->{
            try{
                LinkedHashMap<String,Pick> pool=new LinkedHashMap<>();
                JSONArray cached=new JSONArray(prefs.getString("discovery37","[]"));
                for(int i=0;i<cached.length();i++){JSONObject o=cached.getJSONObject(i);Pick p=discoveryPick(o,copy);if(p!=null)pool.put(p.url+"|"+p.service,p);}
                discoveryFound=pool.size();
                if(!pool.isEmpty())publishDiscovery(pool);
                int cachedPages=prefs.getInt("discovery37pages",0);
                if(cachedPages>=DISCOVERY_PAGES&&System.currentTimeMillis()-prefs.getLong("discovery37time",0)<CATALOG_TTL&&copy.keySet().toString().equals(prefs.getString("discovery37providers","")))return;
                String[] names={"Netflix","Prime Video","Disney+","HBO Max","Globoplay","Paramount+","Apple TV"};int[] ids={8,119,337,1899,307,531,350};
                JSONArray stored=new JSONArray();boolean complete=true;int lastPublished=pool.size();
                for(int page=1;page<=DISCOVERY_PAGES&&!Thread.currentThread().isInterrupted();page++){
                    for(int kind=1;kind<=2;kind++)for(int k=0;k<names.length;k++){
                        if(!copy.containsKey(names[k]))continue;
                        String type=kind==1?"movie":"tv";
                        try{
                            JSONArray results=discoveryJson("discover/"+type+"?language=pt-BR&watch_region=BR&with_watch_providers="+ids[k]+"&with_watch_monetization_types=flatrate&sort_by=popularity.desc&include_adult=false&page="+page,token).getJSONArray("results");
                            for(int j=0;j<results.length();j++){
                                JSONObject o=results.getJSONObject(j);o.put("service",names[k]);o.put("kind",kind);
                                Pick p=discoveryPick(o,copy);
                                if(p!=null){pool.put(p.url+"|"+p.service,p);stored.put(o);}
                            }
                            discoveryFound=pool.size();
                            if(pool.size()-lastPublished>=20){
                                lastPublished=pool.size();
                                publishDiscovery(pool);
                            }
                        }catch(Exception e){
                            complete=false;
                            String m=e.getMessage();
                            discoveryError=m!=null&&m.contains("401")?"Token TMDB inválido (401)":"Falha ao consultar TMDB";
                            android.util.Log.w("VibeCatalog","TMDB discovery failed",e);
                        }
                        Thread.sleep(50);
                    }
                    if(pool.size()>lastPublished){
                        lastPublished=pool.size();
                        publishDiscovery(pool);
                    }
                    if(stored.length()>0){
                        prefs.edit().putString("discovery37",stored.toString()).putInt("discovery37pages",page).apply();
                    }
                }
                if(complete&&stored.length()>0)prefs.edit().putLong("discovery37time",System.currentTimeMillis()).putString("discovery37providers",copy.keySet().toString()).apply();
            }catch(Exception e){android.util.Log.w("VibeCatalog","Discovery interrupted",e);}
            finally{
                discovering=false;
                runOnUiThread(()->{if(!isDestroyed()&&refreshSearch!=null)refreshSearch.run();});
            }
        });
    }
    Pick discoveryPick(JSONObject o,Map<String,String> providers){
        String service=o.optString("service"),pkg=providers.get(service);int kind=o.optInt("kind"),id=o.optInt("id");String title=o.optString(kind==1?"title":"name");if(pkg==null||id<=0||title.isEmpty())return null;
        String bg=o.optString("backdrop_path",""),poster=o.optString("poster_path","");
        Pick p=new Pick(service,kind,title,"https://www.themoviedb.org/"+(kind==1?"movie":"tv")+"/"+id+"/watch?locale=BR",bg.startsWith("/")?"https://image.tmdb.org/t/p/w780"+bg:null);p.pkg=pkg;p.tmdb=String.valueOf(id);p.originalTitle=o.optString(kind==1?"original_title":"original_name");p.vertical=poster.startsWith("/")?"https://image.tmdb.org/t/p/w342"+poster:null;p.summary=o.optString("overview");
        try{p.fresh=Integer.parseInt(o.optString(kind==1?"release_date":"first_air_date").replace("-",""));}catch(Exception ignored){}
        StringBuilder tags=new StringBuilder();JSONArray a=o.optJSONArray("genre_ids");if(a!=null)for(int i=0;i<a.length();i++){switch(a.optInt(i)){case 28:case 10759:tags.append(" action adventure");break;case 12:tags.append(" adventure");break;case 16:tags.append(" animation");break;case 35:tags.append(" comedy");break;case 99:tags.append(" documentary");break;case 18:tags.append(" drama");break;case 14:tags.append(" fantasy");break;case 10765:tags.append(" fantasy science_fiction");break;case 878:tags.append(" science_fiction");break;case 10749:tags.append(" romance");break;case 27:tags.append(" horror");break;case 53:tags.append(" thriller");break;case 9648:tags.append(" mystery");break;case 10751:tags.append(" family");break;}}p.genres=tags.toString();return p;
    }
    void publishDiscovery(Map<String,Pick> pool){
        List<Pick> snapshot=new ArrayList<>(pool.values());discovered=snapshot;
        Map<String,String> providersCopy=new HashMap<>(installed);
        ArrayList<Pick> merged=new ArrayList<>(searchIndex);merged.addAll(snapshot);
        final ArrayList<Pick> builtIndex=buildIndex(providersCopy,merged);
        final ArrayList<Pick> builtProviders=new ArrayList<>(builtIndex);
        builtProviders.removeIf(x->x.service.equals("IPTV"));
        runOnUiThread(()->{
            if(isDestroyed())return;
            searchIndex=builtIndex;
            providerIndex=builtProviders;
            if(updateProviders!=null)updateProviders.run();
            if(extraPage!=null){
                if(refreshSearch!=null)refreshSearch.run();
            }else{
                refreshAvailabilityMarks();refreshServerIndex(searchIndex);invalidateRows();
                if(mode!=0&&detail==null)showCached();
            }
        });
    }
    static ArrayList<Pick> initialCatalog(){
        ArrayList<Pick> fixed=new ArrayList<>(Arrays.asList(catalog()));
        for(Pick p:fixed)p.unconfirmed=true;
        return fixed;
    }
    void restoreHomeSurface(){
        if(mode!=0||detail!=null||extraPage!=null||window==null||weather==null)return;
        if(homeGrid==null||cards.isEmpty()||picks.isEmpty()){
            if(homeGrid!=null)window.removeView(homeGrid);
            homeGrid=null;cards.clear();signature="";showInitialHome();
        }
        if(contentGrid!=null&&contentGrid!=homeGrid)window.removeView(contentGrid);
        contentGrid=homeGrid;shownPage=0;
        if(homeGrid.getParent()==null)add(window,homeGrid,0,px(GRID_Y-TOP),w,homeGrid.getLayoutParams().height);
        window.setClipBounds(null);window.setVisibility(View.VISIBLE);
        homeGrid.setVisibility(View.VISIBLE);homeGrid.setAlpha(1f);
        wash.animate().cancel();wash.setAlpha(0f);
        for(View layer:new View[]{under,backdrop,sideShade,lowerShade}){
            layer.animate().cancel();layer.setVisibility(View.VISIBLE);layer.setAlpha(1f);
        }
        if(active==null||rotation.isEmpty())setRotation(new ArrayList<>(initialCatalog().subList(0,8)));
        if(backdrop.getDrawable()==null){drawn="";drawFeature();}
        featured.setText(active.title);titleLogo.setVisibility(View.VISIBLE);
        featured.setVisibility(titleLogo.getDrawable()==null?View.VISIBLE:View.INVISIBLE);
        heroTarget.setVisibility(View.VISIBLE);
        updateHeroAvailability();
        window.requestLayout();window.invalidate();schedule();
        android.util.Log.i("VibeCatalog","Home restored cards="+cards.size()+" banner="+(backdrop.getDrawable()!=null));
    }
    boolean initialHome;
    void showInitialHome(){
        if(homeGrid!=null||mode!=0)return;
        initialHome=true;
        ArrayList<Pick> local=initialCatalog();
        String last=prefs.getString("homeBanner48","");
        for(int i=0;i<local.size();i++)if(local.get(i).url.equals(last)){Collections.swap(local,0,i);break;}
        ArrayList<Pick> hero=new ArrayList<>(local.subList(0,8));
        picks=new ArrayList<>(local.subList(8,20));
        start=0;shownPage=0;
        contentGrid=homeGrid=new FrameLayout(this);
        add(window,homeGrid,0,px(GRID_Y-TOP),w,px(131));
        setRotation(hero);
        buildCards(homeGrid);
        android.util.Log.i("VibeCatalog","Local home ready: "+cards.size()+" cards");
    }
    void apps(){
        root.removeCallbacks(refreshLater);needsRefresh=true;
        Set<String> hidden=hiddenApps();
        String customOrder=prefs.getString(profileKey()+".appOrder","");
        int page=mode,token=++request;String viewer=historyKey();
        PackageManager pm=getPackageManager();
        catalogWorker.execute(()->{
            if(token!=request)return;
            Map<String,ResolveInfo> map=new LinkedHashMap<>();
            for(String c:new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER,Intent.CATEGORY_LAUNCHER})
                for(ResolveInfo r:pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(c),0)){
                    String p=r.activityInfo.packageName;
                    if(!p.equals(getPackageName()) && r.activityInfo.enabled && r.activityInfo.exported)map.putIfAbsent(p,r);
                }
            List<ResolveInfo> list=new ArrayList<>(map.values());
            Collections.sort(list,new ResolveInfo.DisplayNameComparator(pm));
            if(!customOrder.isEmpty()){
                List<String> saved=Arrays.asList(customOrder.split(","));
                Map<String,Integer> rank=new HashMap<>();
                for(int i=0;i<saved.size();i++)rank.put(saved.get(i),i);
                Collections.sort(list,(x,y)->{
                    Integer xi=rank.get(x.activityInfo.packageName),yi=rank.get(y.activityInfo.packageName);
                    return Integer.compare(xi==null?saved.size():xi,yi==null?saved.size():yi);
                });
            }
            Map<String,String> providers=new LinkedHashMap<>();
            Map<String,String> foundIptv=new LinkedHashMap<>();
            StringBuilder sb=new StringBuilder();
            for(ResolveInfo r:list){
                String pkg=r.activityInfo.packageName;
                sb.append(pkg).append(",");
                String label=r.loadLabel(pm).toString().trim();
                if(isIptvApp(pkg,label))foundIptv.put(pkg,label.isEmpty()?pkg:label);
                String name=service(pkg);
                if(!name.isEmpty())providers.put(name,pkg);
            }
            iptvApps.clear();iptvApps.putAll(foundIptv);
            String chosenIptv=preferredIptvPkg();
            if(!chosenIptv.isEmpty())providers.put("IPTV",chosenIptv);
            for(String candidate:PROVIDER_PACKAGES){
                String name=service(candidate);
                if(!providers.containsKey(name)&&launchable(pm,candidate))providers.put(name,candidate);
            }
            android.util.Log.i("VibeCatalog","Detected services="+providers.keySet()+" iptvApps="+foundIptv.values());
            ArrayList<Pick> quick=buildIndex(providers,Collections.emptyList());
            runOnUiThread(()->{
                if(isDestroyed()||token!=request||!viewer.equals(historyKey()))return;
                if(!loaded){
                    installed=providers;providerIndex=quick;refreshAvailabilityMarks();
                    if(updateProviders!=null)updateProviders.run();
                    if(searchIndex.isEmpty()){searchIndex=quick;if(refreshSearch!=null)refreshSearch.run();}
                }
            });
            long now=System.currentTimeMillis();
            long last=prefs.getLong("catalogLastAttempt29",0);
            if(last>now||now-last>=CATALOG_TTL){
                List<Pick> published=channels(map,pm);
                if(!published.isEmpty()){saveLiveCatalog(published);runOnUiThread(()->{savedGrid[1]=savedGrid[2]=null;});}
                prefs.edit().putLong("catalogLastAttempt29",now).apply();
                last=now;
            }
            Set<String> visiblePackages=new HashSet<>(map.keySet());visiblePackages.addAll(providers.values());
            List<Pick> live=readLiveCatalog(visiblePackages);
            for(Pick item:live)if(!providers.containsKey(item.service)&&item.pkg!=null)providers.put(item.service,item.pkg);
            // Keep IPTV parsing and matching independent of home and app rendering.
            final List<Pick> cachedServer=serverSnapshot;
            final long catalogDue=last+CATALOG_TTL;
            String yt=page!=0?"":map.containsKey(YT)||launchable(pm,YT)?YT:map.containsKey(YT_FIRE)||launchable(pm,YT_FIRE)?YT_FIRE:map.containsKey(YT_PHONE)||launchable(pm,YT_PHONE)?YT_PHONE:"";
            String clipKey=yt+":"+viewer;sb.append(clipKey);
            int day=orbCalendar().get(Calendar.DAY_OF_YEAR);
            ArrayList<Pick> index=buildIndex(providers,live);
            ArrayList<Pick> expanded=new ArrayList<>(index);expanded.addAll(discovered);
            ArrayList<Pick> regular=buildIndex(providers,expanded);
            expanded.addAll(cachedServer);
            ArrayList<Pick> fullIndex=buildIndex(providers,expanded);
            android.util.Log.i("VibeCatalog","Indexed="+fullIndex.size()+" live="+live.size()+" discovery="+discovered.size());
            int today=Integer.parseInt(new SimpleDateFormat("yyyyMMdd",Locale.US).format(orbDate()));
            final ArrayList<Pick> all=banners(index,today);
            Taste viewerTaste=history(viewer,index,map.keySet());
            ArrayList<Pick> feed=page==0?highlights(index,all,viewerTaste,day):new ArrayList<>();
            if(page==0&&feed.isEmpty())feed.addAll(initialCatalog().subList(8,20));
            List<Shelf> rows=page==0?Collections.emptyList():sections(fullIndex,page,viewerTaste,day,viewer);
            for(Shelf r:rows){sb.append(r.name);for(Pick item:r.items)sb.append("|").append(item.url);}
            for(Pick p:feed)sb.append(p.url).append(p.pkg).append(p.unconfirmed);
            for(Pick banner:all)sb.append("|").append(banner.url);
            if(page==0)for(Iterator<ResolveInfo> it=list.iterator();it.hasNext();)
                if(hidden.contains(it.next().activityInfo.packageName))it.remove();
            String key=viewer+":"+page+":"+sb+":"+new TreeSet<>(hidden);
            runOnUiThread(()->{
                if(token!=request||page!=mode||isDestroyed()||!viewer.equals(historyKey()))return;
                lastAppScan=System.currentTimeMillis();
                if(!installed.equals(providers))savedGrid[1]=savedGrid[2]=null;
                installed=providers;
                ArrayList<Pick> latest=new ArrayList<>(regular);latest.addAll(serverSnapshot);searchIndex=latest;providerIndex=regular;refreshAvailabilityMarks();if(updateProviders!=null)updateProviders.run();
                refreshServerIndex(fullIndex);
                if(detail!=null||beforeMove!=null){needsRefresh=true;syncIptv(false);return;}
                nextCatalogRefresh=catalogDue;
                needsRefresh=false;changedDuringDetails=false;
                if(page==0)homeDirty=false;else if(initialHome)homeDirty=true;
                discoverCatalog(providers);syncIptv(false);lastTaste=viewerTaste;tasteOwner=viewer;
                if(refreshSearch!=null)refreshSearch.run();
                if(page!=0){rowGeneration++;loaded=true;showRows(rows,viewer);return;}
                videoPkg=yt;
                syncVideosIfDue();
                List<Clip> clips=yt.isEmpty()?Collections.emptyList():localRow;
                if(homeGrid!=null&&shownPage==0&&key.equals(signature)){if(contentGrid!=null)contentGrid.setVisibility(View.VISIBLE);return;}
                if(homeGrid!=null&&shownPage==0&&page==0&&cards.size()==Math.min(4,feed.size())&&!cards.isEmpty()&&videoKey.equals(clipKey)&&sameApps(list)){
                    signature=key;picks=feed;start=0;setRotation(all);schedule();updateCards();return;
                }
                initialHome=false;heading.setText("Aplicativos");signature=key;loaded=true;
                shownPage=page;start=0;picks=feed;
                if(page==0){setRotation(all);schedule();}
                rendered="";shelves.clear();shelfLabels.clear();
                int prevCard=cards.indexOf(getCurrentFocus());boolean focused=contentGrid!=null&&contentGrid.hasFocus();int prevVideo=videoCards.indexOf(getCurrentFocus());
                if(scroll!=null)scroll.cancel();
                if(contentGrid!=null)window.removeView(contentGrid);tiles.clear();cards.clear();window.scrollTo(0,0);
                FrameLayout grid=new FrameLayout(this);
                videoTop=px(feed.isEmpty()?0:131);
                videoKey=clipKey;videoPkg=yt;videos=clips;videoStart=0;videoCards.clear();videoHeading=null;
                offset=videoTop+px(yt.isEmpty()?30:181);
                int height=page==0?offset+((list.size()+5)/6)*row:px(30)+((feed.size()+3)/4)*px(115);
                contentGrid=homeGrid=grid;
                add(window,grid,0,px(GRID_Y-TOP),w,Math.max(height,px(90)));
                if(heading.getParent()!=null)((ViewGroup)heading.getParent()).removeView(heading);
                if(!feed.isEmpty())buildCards(grid);if(!yt.isEmpty())buildVideos(grid);
                
                add(grid,heading,w/20,offset-px(29),w-w/10,px(26));
                int step=(w-w/10+px(16))/6, width=step-px(16);
                for(ResolveInfo r:list){
                    int i=tiles.size();
                    FrameLayout tile=new FrameLayout(this);tile.setTag(r.activityInfo.packageName);
                    add(grid,tile,w/20+i%6*step,offset+i/6*row+px(6),width,row-px(12));
                    ImageView art=new ImageView(this);art.setClipToOutline(true);
                    add(tile,art,0,0,width,px(68));
                    String name=r.loadLabel(pm).toString();
                    TextView title=label(11.5f,name);title.setGravity(Gravity.CENTER);
                    add(tile,title,0,px(70),width,px(22));
                    add(tile,new View(this),0,0,width,px(68));
                    tile.setContentDescription(name);
                    tiles.add(tile);bind(tile,i);highlight(tile,false);
                    Intent launch=new Intent(Intent.ACTION_MAIN).setClassName(r.activityInfo.packageName,r.activityInfo.name)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                    String pkg=r.activityInfo.packageName;
                    tile.setOnClickListener(v->open(launch));
                    tile.setOnLongClickListener(v->{
                        Uri uri=Uri.parse("package:"+pkg);
                        dialog(name,new String[]{"Abrir","Informações do app","Ocultar","Mover","Desinstalar"},j->{
                            if(j==3){beginMove(tile);return;}
                            if(j==2){
                                Set<String> ids=hiddenApps();ids.add(pkg);
                                int idx=tiles.indexOf(tile);
                                if(idx>=0){
                                    tiles.remove(idx);
                                    if(tile.getParent() instanceof ViewGroup)((ViewGroup)tile.getParent()).removeView(tile);
                                    positionTiles();
                                    if(!tiles.isEmpty())tiles.get(Math.min(idx,tiles.size()-1)).requestFocus();
                                    else weather.requestFocus();
                                }
                                saveHidden(ids);
                                message(name+" ocultado.");
                                return;
                            }
                            open(j==0?launch:new Intent(j==1?Settings.ACTION_APPLICATION_DETAILS_SETTINGS:Intent.ACTION_DELETE,uri));});
                        return true;
                    });
                    if(isDestroyed())return;io.execute(()->{
                        Drawable banner=r.activityInfo.loadBanner(pm);
                        Drawable icon=banner!=null?banner:r.loadIcon(pm);
                        runOnUiThread(()->{
                            if(banner==null)art.setPadding(0,px(10),0,px(10));
                            art.setScaleType(banner==null?ImageView.ScaleType.FIT_CENTER:ImageView.ScaleType.CENTER_CROP);
                            art.setImageDrawable(icon);
                        });
                    });
                }
                selected=Math.max(0,Math.min(selected,tiles.size()-1));
                if(prevCard>=0&&!cards.isEmpty())cards.get(Math.min(prevCard,cards.size()-1)).requestFocus();
                else if(prevVideo>=0&&!videoCards.isEmpty())videoCards.get(Math.min(prevVideo,videoCards.size()-1)).requestFocus();
                else if(tiles.isEmpty()){heading.setText("Aplicativos ocultos · Acesse o perfil para reexibir");if(focused)weather.requestFocus();}
                else if(focused){tiles.get(selected).requestFocus();reveal(selected);}
            });
        });
    }

    interface Choice {void pick(int i);}
    AlertDialog.Builder builder(String title){
        return new AlertDialog.Builder(this,night?android.R.style.Theme_Material_Dialog_Alert:
                android.R.style.Theme_Material_Light_Dialog_Alert){
            @Override public AlertDialog show(){
                AlertDialog d=super.show();currentDialog=d;
                if(android.os.Build.VERSION.SDK_INT>=31 && root!=null)root.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(px(12),px(12),android.graphics.Shader.TileMode.CLAMP));
                Window menu=d.getWindow();
                if(menu!=null){
                    menu.setWindowAnimations(getResources().getIdentifier("VibePopupAnimation","style",getPackageName()));menu.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);menu.setDimAmount(.30f);
                    if(android.os.Build.VERSION.SDK_INT>=31){menu.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);WindowManager.LayoutParams a=menu.getAttributes();a.setBlurBehindRadius(px(30));menu.setAttributes(a);}
                    Drawable background=menu.getDecorView().getBackground();
                    if(background!=null)background.mutate().setAlpha(255);
                    else menu.setBackgroundDrawable(box(lighterSurface(night?0xff171a22:0xffffffff),16,false));
                }
                d.setOnDismissListener(x->{if(currentDialog==d){currentDialog=null;if(android.os.Build.VERSION.SDK_INT>=31 && root!=null)root.setRenderEffect(null);}});
                return d;
            }
        }.setTitle(title);
    }
    void dialog(String title,String[] items,Choice pick){
        builder(title).setItems(items,(d,i)->pick.pick(i)).show();
    }
    void open(Intent intent){
        try{startActivity(intent);}catch(Exception ex){message("Opção indisponível nesta TV");}
    }
    void message(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
    ArrayList<Pick> searchIndex=initialCatalog();
    Runnable refreshSearch;
    final ExecutorService searchWorker=Executors.newSingleThreadExecutor();
    Future<?> searchTask;
    int searchGeneration;
    void cancelSearch(){searchGeneration++;if(searchTask!=null){searchTask.cancel(true);searchTask=null;}}
    static final android.util.LruCache<String,String> normalized=new android.util.LruCache<>(512);
    static String plain(String text){
        if(text==null)return "";
        String old=normalized.get(text);if(old!=null)return old;
        String value=normalizeTitle(text);normalized.put(text,value);return value;
    }
    static String normalizeTitle(String text){
        return java.text.Normalizer.normalize(text,java.text.Normalizer.Form.NFD)
            .replaceAll("\\p{M}+","").toLowerCase(Locale.ROOT)
            .replaceAll("[^\\p{L}\\p{N}]+"," ").trim();
    }
    static boolean hasAvailableKind(List<Pick> index,int kind){
        for(Pick p:index)if((kind==0||p.kind==kind)&&!p.unconfirmed)return true;
        return false;
    }
    static ArrayList<Pick> buildIndex(Map<String,String> providers,List<Pick> live){
        LinkedHashMap<String,Pick> index=new LinkedHashMap<>();
        for(Pick p:catalog()){
            p.pkg=providers.get(p.service);
            p.unconfirmed=p.pkg==null||p.sourceOnly;
            index.put(p.service+"|"+contentId(p),p);
        }
        for(Pick p:live){
            boolean iptv=p.service.equals("IPTV");
            String pkg=providers.get(p.service);
            if(p.title.trim().isEmpty()||(iptv?!p.url.startsWith("vibe-iptv://"):pkg==null))continue;
            String k=p.service+"|"+contentId(p);
            Pick original=index.get(k);
            if(original!=null&&(p.sourceOnly||p.unconfirmed)){
                if(sameGenreIdentity(original,p))original.genres=mergeGenreCodes(original.genres,p.genres);
                continue;
            }
            Pick item=p.copy();item.pkg=pkg;item.unconfirmed=pkg==null;
            if(original!=null&&item.imdb==null&&
                (item.fresh==0||original.fresh==0||item.fresh/10000==original.fresh/10000))item.imdb=original.imdb;
            if(original!=null&&sameGenreIdentity(original,item))item.genres=mergeGenreCodes(original.genres,item.genres);
            index.put(k,item);
        }
        // The same work can carry complementary tags in different services.
        Map<String,Pick> first=new HashMap<>();
        for(Pick item:index.values()){
            String id=contentId(item);Pick existing=first.get(id);
            if(existing==null)first.put(id,item);
            else if(sameGenreIdentity(existing,item)){
                existing.genres=mergeGenreCodes(existing.genres,item.genres);
            }
        }
        for(Pick item:index.values()){
            Pick existing=first.get(contentId(item));
            if(existing!=item&&sameGenreIdentity(existing,item))item.genres=existing.genres;
        }
        return new ArrayList<>(index.values());
    }
    static boolean sameGenreIdentity(Pick a,Pick b){
        if(a.kind!=b.kind)return false;
        if(a.imdb!=null&&!a.imdb.isEmpty()&&b.imdb!=null&&!b.imdb.isEmpty())return a.imdb.equals(b.imdb);
        if(a.tmdb!=null&&!a.tmdb.isEmpty()&&b.tmdb!=null&&!b.tmdb.isEmpty())return a.tmdb.equals(b.tmdb);
        return a.fresh==0||b.fresh==0||a.fresh/10000==b.fresh/10000;
    }
    static String mergeGenreCodes(String a,String b){
        if(a==null||a.isEmpty())return b;
        if(b==null||b.isEmpty()||a.equals(b))return a;
        Set<String> tags=new LinkedHashSet<>();addGenres(tags,a);addGenres(tags,b);
        StringBuilder out=new StringBuilder();
        for(String tag:tags){if(out.length()>0)out.append(' ');out.append(tag);}
        return out.toString();
    }
    static String providerQuery(String q){
        switch(q){
            case "netflix":return "netflix";
            case "amazon":case "amazon prime":case "amazon prime video":case "prime":case "prime video":return "prime video";
            case "max":case "hbo":case "hbo max":case "hbomax":return "hbo max";
            case "apple tv":case "apple tv plus":case "appletv":return "apple tv";
            case "disney":case "disney plus":return "disney";
            case "paramount":case "paramount plus":return "paramount";
            case "globoplay":case "globo play":return "globoplay";
            case "televizo":case "iptv":return "iptv";
            default:return "";
        }
    }
    static final android.util.LruCache<String,Set<String>> searchGenres=new android.util.LruCache<>(60000);
    static Set<String> indexedGenres(Pick p){
        if(p.searchTags!=null&&Objects.equals(p.searchTagCodes,p.genres))return p.searchTags;
        String key=p.title+"\n"+p.genres;
        Set<String> tags=searchGenres.get(key);
        if(tags==null){tags=Collections.unmodifiableSet(genres(p.title,p.genres));searchGenres.put(key,tags);}
        p.searchTagCodes=p.genres;p.searchTags=tags;return tags;
    }
    static class SearchCatalog {
        final List<Pick> source;
        final Map<String,List<Pick>> buckets=new HashMap<>();
        SearchCatalog(List<Pick> source){this.source=source;
            ArrayList<Pick> all=new ArrayList<>(source);all.addAll(initialCatalog());buckets.put("",all);
            for(Pick p:all)for(String tag:indexedGenres(p))buckets.computeIfAbsent(tag,k->new ArrayList<>()).add(p);
        }
        List<Pick> category(String key){return buckets.getOrDefault(key,Collections.emptyList());}
    }
    SearchCatalog searchCatalog;
    static ArrayList<Pick> findTitles(List<Pick> index,String query,String genre){
        String q=plain(query);
        String provider=providerQuery(q);
        String[] terms=q.split(" +");
        ArrayList<Pick> hits=new ArrayList<>();
        Set<String> shown=new HashSet<>();
        for(Pick p:index){
            if(Thread.currentThread().isInterrupted())return hits;
            if(!genre.isEmpty()&&!indexedGenres(p).contains(genre))continue;
            if(!provider.isEmpty()){if(plain(p.service).equals(provider)&&shown.add(contentId(p)))hits.add(p);continue;}
            String key=p.titleKey()+" "+plain(p.service)+(p.kind==1?" filme":" serie");
            boolean ok=true;
            for(String term:terms)if(!key.contains(term)){ok=false;break;}
            if(ok&&shown.add(contentId(p)))hits.add(p);
        }
        Collections.sort(hits,(x,y)->{
            String a=x.titleKey(),b=y.titleKey();
            int diff=(a.equals(q)?0:a.startsWith(q)?1:2)-(b.equals(q)?0:b.startsWith(q)?1:2);
            return diff!=0?diff:a.compareTo(b);
        });
        return hits;
    }
    static ArrayList<Pick> quickFindTitles(List<Pick> index,String query,String genre,int limit){
        String q=plain(query);
        String provider=providerQuery(q);
        String[] terms=q.split(" +");
        ArrayList<Pick> hits=new ArrayList<>();
        Set<String> shown=new HashSet<>();
        for(Pick p:index){
            if(!genre.isEmpty()&&!indexedGenres(p).contains(genre))continue;
            if(!provider.isEmpty()){
                if(plain(p.service).equals(provider)&&shown.add(contentId(p))){
                    hits.add(p);if(hits.size()>=limit)break;
                }
                continue;
            }
            if(q.isEmpty()){
                if(shown.add(contentId(p))){hits.add(p);if(hits.size()>=limit)break;}
                continue;
            }
            String key=p.titleKey()+" "+plain(p.service)+(p.kind==1?" filme":" serie");
            boolean ok=true;
            for(String term:terms)if(!key.contains(term)){ok=false;break;}
            if(ok&&shown.add(contentId(p))){hits.add(p);if(hits.size()>=limit)break;}
        }
        return hits;
    }
    String returnQuery,returnGenre="";
    List<Pick> returnHits;
    List<Pick> returnSnapshot;
    int returnFirst,returnTop;
    final Map<String,List<Pick>> searchResultsCache=new HashMap<>();
    List<Pick> searchResultsSource;
    static String searchFilterKey(String q,String genre){return genre+"\n"+q;}

    int returnPosition;
    void searchContent(){searchContent("",-1);}
    FrameLayout extraPage;
    Runnable refreshDashboard;
    View extraReturn;
    final java.util.IdentityHashMap<View,Integer> extraFocus=new java.util.IdentityHashMap<>();
    final java.util.IdentityHashMap<View,Integer> extraVisibility=new java.util.IdentityHashMap<>();
    void filterAgain(FrameLayout page){if(extraPage==page&&refreshSearch!=null)refreshSearch.run();}
    void closeExtra(){
        if(extraPage==null)return;
        cancelSearch();root.removeView(extraPage);extraPage=null;pageFrost=null;refreshSearch=null;refreshDashboard=null;
        for(View v:extraFocus.keySet())if(v instanceof ViewGroup)((ViewGroup)v).setDescendantFocusability(extraFocus.get(v));extraFocus.clear();
        for(View v:extraVisibility.keySet())v.setVisibility(extraVisibility.get(v));extraVisibility.clear();
        restoreHomeSurface();
        if(extraReturn!=null&&extraReturn.isShown())extraReturn.requestFocus();
    }
    int pageInk(){return night?0xfff4f6fc:0xff172437;}
    int pageMuted(){return night?0xffc5d1df:0xff405268;}
    static final Object MUTED=new Object();
    TextView pageText(float size,String value,int color){
        TextView t=label(size,value);t.setTextColor(color);
        if(color==pageMuted())t.setTag(MUTED);
        return t;
    }
    LinearLayout pageColumn(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    void pageGlass(View v,int radius){
        SurfaceGlass glass=new SurfaceGlass(v,radius,false,false);
        glass.page=true;
        v.setBackground(glass);v.setElevation(px(2));
    }
    void pageFocus(View v,boolean focus,float scale){
        SurfaceGlass g=(SurfaceGlass)v.getBackground();g.focus=focus;g.invalidateSelf();
        float z=focus?scale:1f;
        v.animate().scaleX(z).scaleY(z).translationZ(focus?px(2):0)
            .setDuration(155).setInterpolator(new DecelerateInterpolator()).start();
    }
    void chooseChip(TextView chip,boolean active){
        chip.setActivated(active);
        chip.setTextColor(active?(night?0xff101c2b:Color.WHITE):pageInk());
        chip.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        chip.invalidate();
    }
    TextView pageButton(String title){
        TextView t=pageText(15,title,pageInk());t.setGravity(Gravity.CENTER);t.setPadding(0,0,0,0);
        t.setFocusable(true);pageGlass(t,20);chooseChip(t,false);
        t.setOnFocusChangeListener((v,f)->pageFocus(v,f,1.035f));return t;
    }
    // Freeze the diffuse colors on entry. Scrolling doesn't need a blur pass per card.
    Bitmap pageFrost;
    void styleExtra(){
        if(extraPage==null)return;
        int[] colors=night?new int[]{0xff243143,0xff131b27,0xff10131c}:new int[]{0xffc5e7ef,0xffe1edfa,0xfff8dfcd};
        GradientDrawable base=new GradientDrawable(GradientDrawable.Orientation.TL_BR,colors);
        if(pageFrost==null)extraPage.setBackground(base);
        else{
            BitmapDrawable tint=new BitmapDrawable(getResources(),pageFrost);
            tint.setGravity(Gravity.FILL);tint.setFilterBitmap(true);tint.setAlpha(night?46:55);
            extraPage.setBackground(new LayerDrawable(new Drawable[]{base,tint}));
        }
        recolorPage(extraPage);
    }
    void recolorPage(View v){
        if(v instanceof TextView){
            TextView text=(TextView)v;
            if(v.isActivated())chooseChip(text,true);
            else text.setTextColor(v.getTag()==MUTED?pageMuted():pageInk());
            if(text instanceof EditText)text.setHintTextColor(pageMuted());
        }
        v.invalidate();
        if(v instanceof ViewGroup){
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++)recolorPage(group.getChildAt(i));
        }
    }
    LinearLayout openExtra(View origin){
        closeExtra();extraReturn=origin;extraPage=new FrameLayout(this);
        Bitmap source=detail!=null?detailFrost:frost;
        if(source!=null&&!source.isRecycled())pageFrost=Bitmap.createScaledBitmap(source,12,7,true);
        styleExtra();
        extraPage.setClickable(true);extraPage.setElevation(px(100));root.addView(extraPage,new FrameLayout.LayoutParams(-1,-1));extraPage.bringToFront();extraPage.setAlpha(0f);extraPage.setTranslationY(px(12));extraPage.animate().alpha(1f).translationY(0).setDuration(380).setInterpolator(new DecelerateInterpolator(1.5f)).start();
        for(int i=0;i<root.getChildCount();i++){View v=root.getChildAt(i);if(v==extraPage)continue;extraVisibility.put(v,v.getVisibility());v.setVisibility(View.INVISIBLE);if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;extraFocus.put(v,g.getDescendantFocusability());g.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);}}
        LinearLayout body=pageColumn();body.setPadding(px(38),px(22),px(38),px(22));body.setClipChildren(false);
        extraPage.addView(body,new FrameLayout.LayoutParams(-1,-1));return body;
    }
    void searchContent(String query,int position){
        LinearLayout body=openExtra(searchButton);
        LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);body.addView(top,new LinearLayout.LayoutParams(-1,px(48)));
        LinearLayout searchBar=new LinearLayout(this);searchBar.setGravity(Gravity.CENTER_VERTICAL);pageGlass(searchBar,24);top.setClipChildren(false);
        LinearLayout.LayoutParams barParams=new LinearLayout.LayoutParams(0,px(44),1);barParams.leftMargin=px(100);barParams.rightMargin=px(100);top.addView(searchBar,barParams);
        Magnifier lens=new Magnifier(this);lens.setTextColor(pageInk());lens.setContentDescription("Buscar");searchBar.addView(lens,px(44),px(44));
        EditText input=new EditText(this);input.setSingleLine(true);input.setTextColor(pageInk());input.setHintTextColor(pageMuted());input.setTextSize(0,px(17));input.setHint("Buscar filmes, séries e serviços");input.setText(query);input.setSelection(query.length());input.setPadding(0,0,px(16),0);input.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(0,px(44),1);searchBar.addView(input,ip);lens.setOnClickListener(v->input.requestFocus());
        input.setOnFocusChangeListener((v,on)->{
            SurfaceGlass panel=(SurfaceGlass)searchBar.getBackground();
            panel.focus=on;panel.invalidateSelf();
        });
        searchBar.setTranslationX(px(200));searchBar.setScaleX(.15f);searchBar.animate().translationX(0).scaleX(1).setDuration(500).setInterpolator(new DecelerateInterpolator(1.5f)).start();
        body.setClipChildren(false);body.setClipToPadding(false);
        body.addView(pageText(19,"Explore por categoria",pageInk()),-1,px(40));
        String[] names={"Ação","Animação","Animes","Aventura","Baseado em fatos reais","Biografia","Comédia","Documentário","Drama","Fantasia","Ficção científica","LGBTQ+","Romance","Suspense","Terror","Todos"};
        String[] keys={"action","animation","anime","adventure","based_on_true_story","biography","comedy","documentary","drama","fantasy","science_fiction","lgbtq","romance","thriller","horror",""};
        final String[] genre={position<0?"":returnGenre};
        final List<TextView> chips=new ArrayList<>();
        int cursor=0;
        for(int length:new int[]{6,6,4}){
            LinearLayout line=new LinearLayout(this);line.setClipChildren(false);line.setClipToPadding(false);line.setGravity(Gravity.CENTER_VERTICAL);
            line.setPadding(px(8),px(3),px(8),px(3));
            body.addView(line,-1,px(46));
            for(int c=0;c<length;c++){
                int j=cursor++;TextView chip=pageButton(names[j]);chips.add(chip);
                chip.setTextSize(0,px(12));chip.setSingleLine(false);chip.setMaxLines(2);
                chip.setPadding(px(5),0,px(5),0);
                LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,px(34),names[j].length()>15?1.55f:1f);
                if(c>0)cp.leftMargin=px(10);line.addView(chip,cp);
                chooseChip(chip,genre[0].equals(keys[j]));
                chip.setOnClickListener(v->{
                    if(genre[0].equals(keys[j]))return;
                    genre[0]=keys[j];
                    for(int k=0;k<chips.size();k++)chooseChip(chips.get(k),k==j);
                    if(refreshSearch!=null)refreshSearch.run();
                });
            }
        }
        TextView count=pageText(15,"",pageMuted());body.addView(count,-1,px(32));
        GridView grid=new GridView(this);grid.setFocusable(true);grid.setFocusableInTouchMode(true);grid.setNumColumns(7);
        grid.setPadding(px(4),px(4),px(4),px(6));grid.setHorizontalSpacing(px(12));grid.setVerticalSpacing(px(12));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);grid.setSelector(ring(14,true));grid.setDrawSelectorOnTop(true);
        body.addView(grid,new LinearLayout.LayoutParams(-1,0,1));
        ArrayList<Pick> hits=new ArrayList<>();
        BaseAdapter adapter=new BaseAdapter(){
            public int getCount(){return hits.size();}
            public Pick getItem(int i){return hits.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View old,ViewGroup parent){
                Pick p=getItem(i);
                LinearLayout card=(LinearLayout)old;
                if(card==null){
                    card=pageColumn();pageGlass(card,14);card.setPadding(px(6),px(6),px(6),px(5));
                    card.setLayoutParams(new AbsListView.LayoutParams(-1,(pitch()-px(14))*3/2+px(28)));
                    ImageView art=new ImageView(MainActivity.this);art.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    art.setBackground(box(0x21112036,9,false));art.setClipToOutline(true);
                    card.addView(art,new LinearLayout.LayoutParams(-1,0,1));
                    TextView name=pageText(13,"",pageInk());name.setTypeface(Typeface.create("sans-serif-medium",0));
                    name.setPadding(px(4),px(2),px(4),0);card.addView(name,-1,px(21));
                    TextView service=pageText(11,"",pageMuted());service.setPadding(px(4),0,px(4),0);card.addView(service,-1,px(16));
                }
                TextView name=(TextView)card.getChildAt(1),service=(TextView)card.getChildAt(2);
                String svc=displayService(p);
                name.setText(p.title);name.setTextColor(pageInk());service.setText(svc);service.setTextColor(pageMuted());
                ImageView art=(ImageView)card.getChildAt(0);art.setTag(p.url);
                Bitmap cached=posters.get(p.url);art.setImageBitmap(cached);
                if(cached==null)artPool.execute(()->{
                    try{
                        Bitmap bmp=asset(p,"vertical12",336);if(bmp==null)return;
                        posters.put(p.url,bmp);
                        runOnUiThread(()->{if(!isDestroyed()&&p.url.equals(art.getTag()))art.setImageBitmap(bmp);});
                    }catch(Exception ignored){}
                });
                return card;
            }
        };
        final List<Pick> restoredSource=position>=0?returnSnapshot:null;
        if(position>=0&&returnHits!=null){hits.addAll(returnHits);returnHits=null;returnSnapshot=null;}
        else{
            List<Pick> cachedHits=searchResultsCache.get(searchFilterKey(query,genre[0]));
            if(cachedHits!=null&&!cachedHits.isEmpty())hits.addAll(cachedHits);
            else{
                List<Pick> quickSource=searchIndex.isEmpty()?initialCatalog():searchIndex;
                hits.addAll(quickFindTitles(quickSource,query,genre[0],48));
            }
        }
        count.setText(hits.isEmpty()?"Buscando…":NumberFormat.getIntegerInstance(pt).format(hits.size())+" resultados  ·  buscando mais…");
        grid.setAdapter(adapter);
        grid.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(AdapterView<?> parent){}
            public void onItemSelected(AdapterView<?> parent,View v,int pos,long id){
                // Search focus must not enqueue title-logo network work.
            }
        });
        final FrameLayout searchPage=extraPage;
        final int[] restorePosition={position};
        final String[] lastFilter={query,genre[0]};
        final List<Pick>[] appliedSource=new List[]{restoredSource};
        final Runnable[] pendingRefresh={null};
        final boolean[] queuedRefresh={false};
        if(position>=0){grid.requestFocus();grid.setSelection(Math.min(position,Math.max(0,hits.size()-1)));restorePosition[0]=-1;}

        Runnable filter=()->{
            final String currentQuery=input.getText().toString();
            final boolean sameAsLast=currentQuery.equals(lastFilter[0])&&genre[0].equals(lastFilter[1]);
            if(sameAsLast){
                if(searchTask!=null){
                    queuedRefresh[0]=true;
                    count.setText(hits.isEmpty()?"Buscando…":NumberFormat.getIntegerInstance(pt).format(hits.size())+" resultados  ·  buscando mais…");
                    return;
                }
                if(appliedSource[0]==searchIndex){
                    String totalLabel=hits.isEmpty()?"Nenhum resultado disponível":hits.size()==1?"1 resultado":NumberFormat.getIntegerInstance(pt).format(hits.size())+" resultados";
                    if(discovering)totalLabel+="  ·  buscando mais…";
                    else if(!discoveryError.isEmpty())totalLabel+="  ·  "+discoveryError;
                    else if(discoveryToken().isEmpty()&&searchIndex.size()<=250)totalLabel+="  ·  adicione o Token TMDB em Configurações";
                    count.setText(totalLabel);
                    return;
                }
            }
            cancelSearch();
            queuedRefresh[0]=false;
            final int ticket=searchGeneration;
            final String q=input.getText().toString(), category=genre[0];
            final List<Pick> snapshot=searchIndex.isEmpty()?initialCatalog():searchIndex;
            final boolean sameFilter=q.equals(lastFilter[0])&&category.equals(lastFilter[1]);
            lastFilter[0]=q;lastFilter[1]=category;
            if(!sameFilter){
                List<Pick> immediate=searchResultsCache.get(searchFilterKey(q,category));
                if(immediate==null||immediate.isEmpty())immediate=quickFindTitles(snapshot,q,category,48);
                hits.clear();hits.addAll(immediate);adapter.notifyDataSetChanged();grid.setSelection(0);
            }
            count.setText(hits.isEmpty()?"Buscando…":NumberFormat.getIntegerInstance(pt).format(hits.size())+" resultados  ·  buscando mais…");
            searchTask=searchWorker.submit(()->{
                try {
                if(searchCatalog==null||searchCatalog.source!=snapshot)searchCatalog=new SearchCatalog(snapshot);
                ArrayList<Pick> found=findTitles(searchCatalog.category(category),q,"");
                if(Thread.currentThread().isInterrupted())return;
                runOnUiThread(()->{
                    if(isDestroyed()||extraPage!=searchPage||ticket!=searchGeneration||!q.equals(input.getText().toString())||!category.equals(genre[0]))return;
                    int selected=grid.getSelectedItemPosition(); String selectedUrl=sameFilter&&selected>=0&&selected<hits.size()?hits.get(selected).url:null;
                    appliedSource[0]=snapshot;
                    if(searchResultsSource!=snapshot){searchResultsCache.clear();searchResultsSource=snapshot;}
                    if(searchResultsCache.size()>=24)searchResultsCache.clear();
                    searchResultsCache.put(searchFilterKey(q,category),found);
                    boolean changed=hits.size()!=found.size();
                    if(!changed)for(int i=0;i<hits.size();i++)if(!hits.get(i).url.equals(found.get(i).url)){changed=true;break;}
                    if(changed){hits.clear();hits.addAll(found);adapter.notifyDataSetChanged();}
                    grid.setEnabled(true);
                    boolean morePending=discovering||queuedRefresh[0]||snapshot!=searchIndex;
                    String totalLabel=hits.isEmpty()?"Nenhum resultado disponível":hits.size()==1?"1 resultado":NumberFormat.getIntegerInstance(pt).format(hits.size())+" resultados";
                    if(morePending)totalLabel+="  ·  buscando mais…";
                    else if(!discoveryError.isEmpty())totalLabel+="  ·  "+discoveryError;
                    else if(discoveryToken().isEmpty()&&snapshot.size()<=250)totalLabel+="  ·  adicione o Token TMDB em Configurações";
                    count.setText(totalLabel);
                    if(restorePosition[0]>=0&&!hits.isEmpty()){grid.requestFocus();grid.setSelection(Math.min(restorePosition[0],hits.size()-1));}
                    else if(changed&&selectedUrl!=null){int target=Math.max(0,Math.min(selected,hits.size()-1));for(int i=0;i<hits.size();i++)if(selectedUrl.equals(hits.get(i).url)){target=i;break;}grid.setSelection(target);}
                    else if(!sameFilter)grid.setSelection(0);
                    restorePosition[0]=-1;
                    searchTask=null;
                    if(queuedRefresh[0]||snapshot!=searchIndex){queuedRefresh[0]=false;filterAgain(searchPage);}
                });
                } catch(RuntimeException e){android.util.Log.e("VibeCatalog","Search indexing failed",e);runOnUiThread(()->{if(extraPage==searchPage&&ticket==searchGeneration){searchTask=null;count.setText(NumberFormat.getIntegerInstance(pt).format(hits.size())+" resultados · atualização indisponível");}});}
            });
        };
        refreshSearch=()->{
            if(pendingRefresh[0]!=null)return;
            pendingRefresh[0]=()->{pendingRefresh[0]=null;if(extraPage==searchPage)filter.run();};
            root.postDelayed(pendingRefresh[0],120);
        };
        if(!discovering&&!discoveryToken().isEmpty()&&(prefs.getInt("discovery37pages",0)<DISCOVERY_PAGES||searchIndex.size()<=250||System.currentTimeMillis()-prefs.getLong("discovery37time",0)>=CATALOG_TTL))discoverCatalog(installed);
        filter.run();
        input.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int n,int after){}public void onTextChanged(CharSequence s,int st,int before,int n){}public void afterTextChanged(android.text.Editable e){filter.run();}});
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);input.setOnEditorActionListener((v,action,e)->{((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(input.getWindowToken(),0);grid.requestFocus();return true;});
        grid.setOnItemClickListener((parent,v,pos,id)->{if(pos<0||pos>=hits.size())return;Pick pick=hits.get(pos);String q=input.getText().toString();returnHits=new ArrayList<>(hits);returnSnapshot=appliedSource[0];returnFirst=grid.getFirstVisiblePosition();returnTop=grid.getChildCount()>0?grid.getChildAt(0).getTop():0;closeExtra();if(detail!=null)clearDetail(false);returnQuery=q;returnGenre=genre[0];returnPosition=pos;openDetails(pick,searchButton);});
        if(position<0)input.requestFocus();
    }
    static class Magnifier extends TextView {
        final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        Magnifier(Context c){super(c);pen.setStrokeCap(Paint.Cap.ROUND);pen.setStyle(Paint.Style.STROKE);}
        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);
            float unit=Math.min(getWidth(),getHeight())/38f;
            canvas.save();canvas.translate(getWidth()/2f,getHeight()/2f);canvas.scale(unit,unit);
            pen.setColor(getCurrentTextColor());pen.setStrokeWidth(1.9f);
            canvas.drawCircle(-1.8f,-1.8f,6.65f,pen);
            pen.setStrokeWidth(2.4f);
            canvas.drawLine(3.1f,3.1f,8.3f,8.3f,pen);
            canvas.restore();
        }
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);setIntent(intent);
        if(intent.hasCategory(Intent.CATEGORY_HOME))resetHome("home-intent");
        else checkRemoteTest(intent);
    }
    void homeSettings(){
        dialog("Tela inicial padrão",new String[]{"Usar o OrbTV como padrão","Escolher outro launcher","Botão Home dentro do OrbTV","Testar controle TCL","Restaurar botão Home do controle"},i->{
            if(i==3){root.post(()->startRemoteTest());return;}
            if(i==4){prefs.edit().remove("remoteHome20").apply();message("Home padrão restaurado");return;}
            if(i==2){
                builder("Botão Home").setMessage("Em Acessibilidade, ative OrbTV — Botão Home. O serviço trata Home no OrbTV. Se você configurar outra tecla, o OrbTV salva essa escolha no aparelho. Não lê o conteúdo da tela. Para desligar, desative o serviço no mesmo menu.")
                    .setPositiveButton("Abrir acessibilidade",(d,j)->open(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))
                    .setNegativeButton("Cancelar",null).show();return;
            }
            if(i==0&&Build.VERSION.SDK_INT>=29){
                try{
                    android.app.role.RoleManager roles=getSystemService(android.app.role.RoleManager.class);
                    if(roles!=null&&roles.isRoleAvailable(android.app.role.RoleManager.ROLE_HOME)){
                        if(roles.isRoleHeld(android.app.role.RoleManager.ROLE_HOME)){message("O OrbTV já é a tela inicial padrão");return;}
                        startActivityForResult(roles.createRequestRoleIntent(android.app.role.RoleManager.ROLE_HOME),68);return;
                    }
                }catch(Exception ignored){}
            }
            try{startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));}
            catch(Exception e){builder("Tela inicial").setMessage("Esta TV não oferece o seletor de início. Use o computador com Definir-padrao.cmd ou Restaurar-padrao.cmd.").setPositiveButton("OK",null).show();}
        });
    }

    boolean profileInitialized;
    int profileGeneration;

    String firstName="";
    Bitmap face;
    String choosingPhoto;
    String profileKey(){return "identity6."+UUID.nameUUIDFromBytes(account.getBytes(java.nio.charset.StandardCharsets.UTF_8));}
    void initProfile(){
        profileInitialized=true;profileGeneration++;
        firstName="";face=null;
        if(!account.isEmpty()){
            firstName=prefs.getString(profileKey(),"");
            face=BitmapFactory.decodeFile(new File(getFilesDir(),profileKey()).getPath());
        }
        setIdentity(firstName,face);
        if(!account.isEmpty()){
            requestProfile(false);
        }
    }
    static Cipher cipher(String account,byte[] salt,byte[] iv,int mode)throws Exception{
        PBEKeySpec spec=new PBEKeySpec(account.trim().toLowerCase(Locale.ROOT).toCharArray(),salt,60000,128);
        byte[] key=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).getEncoded();
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv));
        return c;
    }
    static String[] readCard(String account,InputStream stream)throws Exception{
        try(DataInputStream in=new DataInputStream(stream)){
            byte[] salt=new byte[16],iv=new byte[12];
            in.readFully(salt);in.readFully(iv);
            int size=in.readUnsignedShort();
            if(size<17||size>4096)throw new IOException();
            byte[] data=new byte[size];in.readFully(data);
            return new String(cipher(account,salt,iv,Cipher.DECRYPT_MODE).doFinal(data),StandardCharsets.UTF_8).split("\n",2);
        }
    }

    Bitmap googlePhoto(String picture)throws Exception{
        URL url=new URL(picture);
        for(int step=0;step<4;step++){
            if(!"https".equals(url.getProtocol())||!url.getHost().endsWith(".googleusercontent.com"))return null;
            HttpURLConnection img=(HttpURLConnection)url.openConnection();
            img.setInstanceFollowRedirects(false);img.setConnectTimeout(4500);img.setReadTimeout(7000);
            try{
                int status=img.getResponseCode();
                if(status>=300&&status<400){url=new URL(url,img.getHeaderField("Location"));continue;}
                if(status!=200)return null;
                try(InputStream in=img.getInputStream()){return scaled(in,160);}
            }finally{img.disconnect();}
        }
        return null;
    }
    boolean validProfile(String owner,int gen){
        return !isDestroyed()&&!isFinishing()&&gen==profileGeneration&&owner.equals(account);
    }
    void requestProfile(boolean interactive){
        String owner=account;
        if(owner.isEmpty())return;
        int gen=++profileGeneration;
        if(interactive)prefs.edit().putBoolean(profileKey()+".manual",false).apply();
        if(!interactive&&prefs.getBoolean(profileKey()+".manual",false))return;
        final boolean cached=face!=null&&!firstName.isEmpty();
        final String stamp=profileKey()+".updated";
        if(!interactive&&cached&&System.currentTimeMillis()-prefs.getLong(stamp,0)<86400000L)return;
        io.execute(()->{
            String[] card=null;
            try{card=readCard(owner,getAssets().open("profile.bin"));}catch(Exception ignored){}
            if(card==null){
                runOnUiThread(()->{if(validProfile(owner,gen))queryGoogle(owner,gen,interactive);});
                return;
            }
            String first=card[0];
            runOnUiThread(()->{if(validProfile(owner,gen)&&firstName.isEmpty())remember(first,null);});
            Bitmap photo=null;
            try{photo=googlePhoto(card[1]);}catch(Exception ignored){}
            Bitmap result=photo;
            runOnUiThread(()->{
                if(!validProfile(owner,gen))return;
                if(result!=null){
                    remember(first,result);prefs.edit().putLong(stamp,System.currentTimeMillis()).apply();
                }
                queryGoogle(owner,gen,false);
                if(interactive&&result==null&&face==null)message("Nome encontrado. A foto ainda não carregou.");
            });
        });
    }
    void profileIssue(boolean interactive,int gen,String reason){
        if(gen!=profileGeneration||isDestroyed()||isFinishing())return;
        android.util.Log.i("VibeNav","profile: "+reason);
        if(interactive)message(reason);
    }
    void remember(String given,Bitmap bmp){
        if(account.isEmpty())return;
        if(given!=null&&!given.trim().isEmpty()&&!given.contains("@")&&!"null".equals(given)){
            firstName=given.trim().split("\\s+")[0];prefs.edit().putString(profileKey(),firstName).apply();
        }
        if(bmp!=null){
            face=bmp;String key=profileKey();
            io.execute(()->{try(FileOutputStream out=openFileOutput(key,MODE_PRIVATE)){bmp.compress(Bitmap.CompressFormat.PNG,100,out);}catch(Exception ignored){}});
        }
        setIdentity(firstName,face);
    }
    void localIdentity(){
        dialog("Personalizar este perfil",new String[]{"Editar primeiro nome","Escolher foto na TV","Sincronizar com Google"},i->{
            if(i==2){requestProfile(true);return;}
            if(i==0){
                EditText name=new EditText(this);name.setSingleLine(true);name.setHint("Primeiro nome");name.setText(firstName);
                builder("Nome exibido na TV").setView(name).setPositiveButton("Salvar",(d,j)->{
                    String val=name.getText().toString().trim();
                    if(val.isEmpty()||val.contains("@")){message("Digite apenas o primeiro nome");return;}
                    profileGeneration++;prefs.edit().putBoolean(profileKey()+".manual",true).apply();remember(val,null);
                }).setNegativeButton("Cancelar",null).show();
            }else{
                choosingPhoto=account;
                try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"),93);}
                catch(Exception ex){try{startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*"),93);}
                catch(Exception missing){message("Instale um gerenciador de arquivos na TV para selecionar a foto.");}}
            }
        });
    }
    void importPhoto(Uri uri){
        String owner=choosingPhoto;
        if(owner==null||!owner.equals(account)||uri==null||!"content".equals(uri.getScheme()))return;
        int gen=++profileGeneration;
        io.execute(()->{
            try(InputStream in=getContentResolver().openInputStream(uri)){
                Bitmap photo=scaled(in,192);
                if(photo==null)throw new IOException();
                runOnUiThread(()->{if(owner.equals(account)&&gen==profileGeneration&&!isDestroyed()){
                    prefs.edit().putBoolean(profileKey()+".manual",true).apply();remember(null,photo);
                }});
            }catch(Exception e){runOnUiThread(()->message("Escolha uma imagem JPG ou PNG de até 3 MB."));}
        });
    }

    static int fitProfile(int measured,int inset,int maxWidth){
        return Math.min(measured+inset,maxWidth);
    }
    android.animation.ValueAnimator profileWidthAnimator;
    void resizeProfile(){resizeProfile(false);}
    void resizeProfile(boolean animate){
        int edge=w-w/20, gap=px(8), collapsed=px(34), inset=px(46);
        FrameLayout.LayoutParams navLp=(FrameLayout.LayoutParams)bar.getLayoutParams();
        FrameLayout.LayoutParams icon=(FrameLayout.LayoutParams)searchButton.getLayoutParams();
        int maxWidth=edge-navLp.leftMargin-navLp.width-icon.width-2*gap;
        int measured=(int)Math.ceil(android.text.Layout.getDesiredWidth(username.getText(),username.getPaint()))+px(2);
        int expanded=fitProfile(measured,inset,Math.max(collapsed,maxWidth));
        FrameLayout.LayoutParams text=(FrameLayout.LayoutParams)username.getLayoutParams();
        text.width=Math.max(0,expanded-inset);username.setLayoutParams(text);
        FrameLayout.LayoutParams pill=(FrameLayout.LayoutParams)profile.getLayoutParams();
        int target=profile.hasFocus()?expanded:collapsed;
        if(profileWidthAnimator!=null)profileWidthAnimator.cancel();
        if(!animate||pill.width==target){applyProfileWidth(target,edge,gap,collapsed,expanded);return;}
        profileWidthAnimator=android.animation.ValueAnimator.ofInt(pill.width,target);
        profileWidthAnimator.setDuration(350);profileWidthAnimator.setInterpolator(new DecelerateInterpolator());
        profileWidthAnimator.addUpdateListener(a->applyProfileWidth((Integer)a.getAnimatedValue(),edge,gap,collapsed,expanded));
        profileWidthAnimator.start();
    }
    void applyProfileWidth(int width,int edge,int gap,int collapsed,int expanded){
        FrameLayout.LayoutParams pill=(FrameLayout.LayoutParams)profile.getLayoutParams();
        pill.width=width;pill.leftMargin=edge-width;profile.setLayoutParams(pill);
        FrameLayout.LayoutParams icon=(FrameLayout.LayoutParams)searchButton.getLayoutParams();
        icon.leftMargin=pill.leftMargin-gap-icon.width;searchButton.setLayoutParams(icon);
        float progress=Math.max(0f,Math.min(1f,(width-collapsed)/(float)Math.max(1,expanded-collapsed)));
        username.setAlpha(progress);username.setVisibility(progress>0?View.VISIBLE:View.INVISIBLE);
    }
    void setIdentity(String given,Bitmap photo){
        String first=given.trim().split("\\s+")[0];
        if(first.contains("@"))first="";
        String label=account.isEmpty()?"Entrar":first.isEmpty()?"Perfil":first;
        username.setText(label);resizeProfile();
        avatar.setText(first.isEmpty()?"V":first.substring(0,first.offsetByCodePoints(0,1)).toUpperCase(pt));
        portrait.setImageBitmap(photo);
        portrait.setVisibility(photo==null?View.GONE:View.VISIBLE);
        profile.setContentDescription(account.isEmpty()?"Entrar com Google":"Perfil · "+label);
    }
    void queryGoogle(String owner,int generation,boolean interactive){
        Account google=new Account(owner,"com.google");
        if(interactive)prefs.edit().putBoolean(profileKey()+".sync",true).apply();
        String scope="oauth2:https://www.googleapis.com/auth/userinfo.profile";
        AccountManager am=AccountManager.get(this);
        AccountManagerCallback<android.os.Bundle> callback=future->{
            if(isDestroyed()||isFinishing()||generation!=profileGeneration)return;
            try{
                android.os.Bundle bundle=future.getResult();
                String token=bundle.getString(AccountManager.KEY_AUTHTOKEN);
                if(token==null||!owner.equals(bundle.getString(AccountManager.KEY_ACCOUNT_NAME,owner)))throw new SecurityException();
                io.execute(()->{
                    try{
                        HttpURLConnection c=(HttpURLConnection)new URL("https://www.googleapis.com/oauth2/v2/userinfo").openConnection();
                        c.setInstanceFollowRedirects(false);c.setConnectTimeout(5500);c.setReadTimeout(5500);
                        c.setRequestProperty("Authorization","Bearer "+token);
                        StringBuilder raw=new StringBuilder();
                        try(BufferedReader r=new BufferedReader(new InputStreamReader(c.getInputStream(),"UTF-8"))){
                            String line;while((line=r.readLine())!=null&&raw.length()<30000)raw.append(line);
                        }finally{c.disconnect();}
                        JSONObject obj=new JSONObject(raw.toString());
                        String given=obj.optString("given_name",obj.optString("name",""));
                        String picture=obj.optString("picture","");
                        Bitmap bmp=null;
                        try{bmp=googlePhoto(picture);}catch(Exception ignored){}
                        Bitmap result=bmp;
                        runOnUiThread(()->{
                            if(generation!=profileGeneration||!owner.equals(account)||isDestroyed())return;
                            remember(given,result);
                            if(result!=null&&!given.isEmpty())prefs.edit().putLong(profileKey()+".updated",System.currentTimeMillis()).apply();
                            else profileIssue(interactive,generation,"Dados incompletos. O perfil salvo foi mantido.");
                        });
                    }catch(Exception ex){runOnUiThread(()->{profileIssue(interactive,generation,"Falha na consulta de perfil. Tente novamente.");});}
                });
            }catch(Exception e){profileIssue(interactive,generation,"Não foi possível concluir a autenticação do perfil na TV.");}
        };
        try{
            if(interactive)am.getAuthToken(google,scope,null,this,callback,null);
            else am.getAuthToken(google,scope,null,false,callback,null);
        }catch(Exception e){profileIssue(interactive,generation,"Consulta de perfil indisponível na TV.");}
    }
    void audioSettings(boolean bluetooth){
        try{startActivity(new Intent(bluetooth?Settings.ACTION_BLUETOOTH_SETTINGS:Settings.ACTION_SOUND_SETTINGS));}
        catch(Exception e){open(new Intent(Settings.ACTION_SETTINGS));}
    }
    void voiceOptions(){
        builder("Ok Google na TV").setMessage("Para deixar apenas o Nest responder, desative a ativação por voz sem controle nas configurações da TCL ou use a chave física do microfone, se houver. Essa alteração continua valendo depois de desconectar a caixa. O Bluetooth não informa ao OrbTV quando o Nest está ouvindo.")
            .setPositiveButton("Configurações da TV",(d,i)->open(new Intent(Settings.ACTION_SETTINGS)))
            .setNegativeButton("Fechar",null).show();
    }
    static final int SOUND=MediaRouter.ROUTE_TYPE_LIVE_AUDIO;
    void routeFallback(boolean bluetooth){
        builder("Saída de áudio").setMessage(bluetooth?"Escolha a caixa conectada nas opções de Bluetooth da TCL. Se necessário, conecte a caixa novamente.":"Selecione os alto-falantes da TV nas opções de som da TCL. Se a TV mantiver o Bluetooth, desconecte a caixa sem remover o pareamento.")
          .setPositiveButton(bluetooth?"Bluetooth":"Som da TV",(d,i)->audioSettings(bluetooth))
          .setNeutralButton(bluetooth?"Som da TV":"Bluetooth",(d,i)->audioSettings(!bluetooth))
          .setNegativeButton("Fechar",null).show();
    }
    void selectOutput(MediaRouter router,MediaRouter.RouteInfo target,boolean bluetooth){
        if(target==null||!target.isEnabled()){routeFallback(bluetooth);return;}
        try{
            router.selectRoute(SOUND,target);
            root.postDelayed(()->{
                if(!foreground||isDestroyed()||isFinishing())return;
                if(router.getSelectedRoute(SOUND)==target)message("Saída selecionada pelo Android · "+target.getName());
                else routeFallback(bluetooth);
            },1100);
        }catch(RuntimeException e){routeFallback(bluetooth);}
    }
    void nest(){
        MediaRouter router=(MediaRouter)getSystemService(MEDIA_ROUTER_SERVICE);
        ArrayList<MediaRouter.RouteInfo> routes=new ArrayList<>();
        ArrayList<String> names=new ArrayList<>();
        MediaRouter.RouteInfo tv=null,active=null;
        try{
            active=router.getSelectedRoute(SOUND);tv=router.getDefaultRoute();
            for(int i=0;i<router.getRouteCount();i++){
                MediaRouter.RouteInfo route=router.getRouteAt(i);
                if(Build.VERSION.SDK_INT>=24&&route.getDeviceType()==MediaRouter.RouteInfo.DEVICE_TYPE_BLUETOOTH
                        &&(route.getSupportedTypes()&SOUND)!=0&&route.isEnabled())routes.add(route);
            }
            if(Build.VERSION.SDK_INT>=24&&tv.getDeviceType()!=MediaRouter.RouteInfo.DEVICE_TYPE_TV
                &&tv.getDeviceType()!=MediaRouter.RouteInfo.DEVICE_TYPE_UNKNOWN)tv=null;
        }catch(RuntimeException ex){tv=null;}
        MediaRouter.RouteInfo local=tv;
        names.add("Alto-falantes da TV");
        for(MediaRouter.RouteInfo r:routes)names.add("Bluetooth · "+r.getName());
        if(routes.isEmpty())names.add("Alto-falante Bluetooth");
        int more=names.size();
        names.add("Parear ou desconectar uma caixa");names.add("Som e sincronismo da TCL");
        names.add("Ativação por voz na TV");names.add("Rede e controle por voz");
        dialog("Saída de áudio"+(active==null?"":" · "+active.getName()),names.toArray(new String[0]),i->{
            if(i==0)selectOutput(router,local,false);
            else if(i<more)selectOutput(router,routes.isEmpty()?null:routes.get(i-1),true);
            else if(i==more)audioSettings(true);
            else if(i==more+1)audioSettings(false);
            else if(i==more+2)voiceOptions();
            else networkOptions();
        });
    }
    void networkOptions(){
        dialog("Rede e controle por voz",new String[]{"Rede e modo de espera","Como controlar por voz"},index->{ int i=index+2;
            if(i==3){
                builder("Google Home").setMessage("Na mesma rede, adicione a TCL e o Nest Audio à mesma casa e escolha a TCL como TV padrão do Nest. Para ligar por voz, procure Rede em espera ou Início rápido na TV. A compatibilidade varia por modelo. O Bluetooth pode introduzir atraso.").setPositiveButton("OK",null).show();
                return;
            }
            try{startActivity(new Intent(i==0?Settings.ACTION_BLUETOOTH_SETTINGS:i==1?Settings.ACTION_SOUND_SETTINGS:Settings.ACTION_WIFI_SETTINGS));}
            catch(Exception ex){open(new Intent(Settings.ACTION_SETTINGS));}
        });
    }


    final ExecutorService iptvWorker=Executors.newSingleThreadExecutor();
    volatile boolean iptvBusy; volatile int iptvGeneration;
    static final String IPTV_KEY="vibe_iptv39";
    javax.crypto.SecretKey iptvKey() throws Exception {
        java.security.KeyStore ks=java.security.KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(!ks.containsAlias(IPTV_KEY)){
            javax.crypto.KeyGenerator kg=javax.crypto.KeyGenerator.getInstance("AES","AndroidKeyStore");
            kg.init(new android.security.keystore.KeyGenParameterSpec.Builder(IPTV_KEY,3).setBlockModes("GCM").setEncryptionPaddings("NoPadding").build());kg.generateKey();
        }
        return (javax.crypto.SecretKey)ks.getKey(IPTV_KEY,null);
    }
    String iptvSeal(String value)throws Exception{
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,iptvKey());
        return android.util.Base64.encodeToString(c.getIV(),2)+":"+android.util.Base64.encodeToString(c.doFinal(value.getBytes("UTF-8")),2);
    }
    JSONObject iptvCredentials()throws Exception{return readProtected("iptv39credentials");}
    JSONObject readProtected(String pref)throws Exception{
        String[] a=prefs.getString(pref,"").split(":",2);if(a.length!=2)return null;
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,iptvKey(),new GCMParameterSpec(128,android.util.Base64.decode(a[0],2)));
        return new JSONObject(new String(c.doFinal(android.util.Base64.decode(a[1],2)),"UTF-8"));
    }
    final java.util.concurrent.ConcurrentHashMap<String,String> m3uStreams=new java.util.concurrent.ConcurrentHashMap<>();
    final java.util.concurrent.ConcurrentHashMap<String,String> iptvApps=new java.util.concurrent.ConcurrentHashMap<>();
    static final String[] IPTV_KEYWORDS={"televizo","tivimate","smarters","xciptv","ottnavigator","ott navigator","saimo","smartiptv","smart iptv","siptv","flixiptv","flix iptv","ssiptv","ss iptv","unitv","kodi","vlc","iptv"};
    boolean isIptvApp(String pkg,String label){
        if(pkg==null||pkg.equals(getPackageName()))return false;
        String hay=(pkg+" "+label).toLowerCase(Locale.ROOT);
        for(String k:IPTV_KEYWORDS)if(hay.contains(k))return true;
        return false;
    }
    boolean hasIptvCatalog(){
        return prefs.contains("iptv39credentials")||prefs.contains("iptvM3uCredentials");
    }
    String preferredIptvPkg(){
        String saved=prefs.getString("iptv.player","");
        if(!saved.isEmpty()&&launchable(getPackageManager(),saved))return saved;
        for(Map.Entry<String,String> e:iptvApps.entrySet()){
            String l=e.getValue().toLowerCase(Locale.ROOT);
            if(l.contains("televizo")||e.getKey().toLowerCase(Locale.ROOT).contains("televizo"))return e.getKey();
        }
        Iterator<String> it=iptvApps.keySet().iterator();
        return it.hasNext()?it.next():"";
    }
    String iptvAppName(String pkg){
        if(pkg==null||pkg.isEmpty())return "IPTV";
        String cached=iptvApps.get(pkg);
        if(cached!=null&&!cached.isEmpty())return cached;
        try{return getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg,0)).toString();}catch(Exception ignored){return "IPTV";}
    }
    void applyIptvPlayer(String pkg){
        if(pkg==null||pkg.isEmpty())prefs.edit().remove("iptv.player").apply();
        else prefs.edit().putString("iptv.player",pkg).apply();
        String chosen=preferredIptvPkg();
        if(!chosen.isEmpty()){
            installed.put("IPTV",chosen);
            for(Pick s:serverSnapshot)if(s.service.equals("IPTV"))s.pkg=chosen;
            for(Pick m:confirmedIptv.values())m.pkg=chosen;
        }
        refreshServerIndex(searchIndex);
        if(updateIptvButton!=null)updateIptvButton.run();
        refreshAvailabilityMarks();
        message("Player de IPTV padrão: "+iptvAppName(chosen));
    }
    void iptvPlayerDialog(){
        ArrayList<String> pkgs=new ArrayList<>(iptvApps.keySet());
        String currentPkg=preferredIptvPkg();
        if(!currentPkg.isEmpty()&&!pkgs.contains(currentPkg))pkgs.add(0,currentPkg);
        String[] labels=new String[pkgs.size()+2];
        labels[0]="Automático"+(currentPkg.isEmpty()?"":" ("+iptvAppName(currentPkg)+")");
        for(int j=0;j<pkgs.size();j++){
            String p=pkgs.get(j);
            String nm=iptvAppName(p);
            labels[j+1]=(p.equals(currentPkg)?"✓ ":"")+nm;
        }
        labels[pkgs.size()+1]="Outro aplicativo instalado…";
        dialog("Player de IPTV padrão",labels,idx->{
            if(idx==0){applyIptvPlayer("");return;}
            if(idx==pkgs.size()+1){pickAnyIptvApp();return;}
            applyIptvPlayer(pkgs.get(idx-1));
        });
    }
    void pickAnyIptvApp(){
        PackageManager pm=getPackageManager();
        Map<String,String> all=new LinkedHashMap<>();
        for(String cat:new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER,Intent.CATEGORY_LAUNCHER}){
            for(ResolveInfo r:pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(cat),0)){
                String p=r.activityInfo.packageName;
                if(p.equals(getPackageName())||!r.activityInfo.enabled||!r.activityInfo.exported)continue;
                all.putIfAbsent(p,r.loadLabel(pm).toString().trim());
            }
        }
        if(all.isEmpty()){message("Nenhum aplicativo encontrado.");return;}
        ArrayList<Map.Entry<String,String>> list=new ArrayList<>(all.entrySet());
        Collections.sort(list,(a,b)->a.getValue().compareToIgnoreCase(b.getValue()));
        String[] names=new String[list.size()];
        for(int i=0;i<list.size();i++)names[i]=list.get(i).getValue();
        dialog("Escolher app de IPTV",names,idx->{
            String pkg=list.get(idx).getKey();
            iptvApps.put(pkg,list.get(idx).getValue());
            applyIptvPlayer(pkg);
        });
    }
    void iptvMenu(){
        String curPlayer=iptvApps.isEmpty()?"nenhum detectado":iptvAppName(preferredIptvPkg());
        dialog("IPTV",new String[]{"Conectar servidor Xtream Codes","Conectar lista M3U (URL)","Player de IPTV padrão · "+curPlayer,"Atualizar catálogo agora","Desconectar e limpar catálogo"},i->{
            if(i==0){
                LinearLayout form=new LinearLayout(this);form.setOrientation(1);form.setPadding(px(20),0,px(20),0);
                EditText server=new EditText(this),user=new EditText(this),pass=new EditText(this);
                server.setHint("URL do servidor (HTTP ou HTTPS)");user.setHint("Usuário");pass.setHint("Senha");pass.setInputType(129);
                for(EditText e:new EditText[]{server,user,pass}){e.setSingleLine(true);e.setTextColor(night?0xfff5f7fa:0xff172437);e.setHintTextColor(night?0xffb9c5d3:0xff526174);e.setBackground(box(night?0xff293947:0xffe4ebf2,12,false));e.setPadding(px(14),px(10),px(14),px(10));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=px(10);form.addView(e,lp);}
                builder("Conectar IPTV").setView(form).setPositiveButton("Conectar",(d,b)->{
                    try{String url=server.getText().toString().trim().replaceAll("/+$","");URI uri=new URI(url);
                        if(!("https".equalsIgnoreCase(uri.getScheme())||"http".equalsIgnoreCase(uri.getScheme()))||uri.getHost()==null||uri.getUserInfo()!=null||uri.getQuery()!=null||uri.getFragment()!=null)throw new Exception();
                        if(user.length()==0||pass.length()==0)throw new Exception();
                        if("http".equalsIgnoreCase(uri.getScheme()))message("Atenção: HTTP transmite credenciais sem criptografia.");
                        String sealed=iptvSeal(new JSONObject().put("url",url).put("user",user.getText().toString()).put("pass",pass.getText().toString()).toString());
                        iptvGeneration++;prefs.edit().putString("iptv39credentials",sealed).remove("iptv39time").remove("iptv39cache").apply();clearIptvIndex();syncIptv(true);
                    }catch(Exception ex){message("Use URL HTTP ou HTTPS válida, usuário e senha. Android 6 ou superior necessário.");}
                }).setNegativeButton("Cancelar",null).show();
            }else if(i==1){
                m3uConnectDialog();
            }else if(i==2){
                iptvPlayerDialog();
            }else if(i==3){
                boolean hasXtream=prefs.contains("iptv39credentials");
                boolean hasM3u=prefs.contains("iptvM3uCredentials");
                if(!hasXtream&&!hasM3u){message("Conecte um servidor Xtream Codes ou lista M3U primeiro.");return;}
                if(hasXtream)syncIptv(true);
                if(hasM3u)syncM3u(true);
            }else{
                iptvGeneration++;
                prefs.edit().remove("iptv39credentials").remove("iptv39cache").remove("iptv39time")
                    .remove("iptvM3uCredentials").remove("iptvM3uCache").remove("iptvM3uTime").apply();
                clearIptvIndex();message("IPTV desconectada");
            }
        });
    }
    void m3uConnectDialog(){
        LinearLayout form=new LinearLayout(this);form.setOrientation(1);form.setPadding(px(20),0,px(20),0);
        EditText input=new EditText(this);
        input.setHint("URL da lista M3U / M3U8 (HTTP ou HTTPS)");
        input.setSingleLine(true);
        input.setTextColor(night?0xfff5f7fa:0xff172437);
        input.setHintTextColor(night?0xffb9c5d3:0xff526174);
        input.setBackground(box(night?0xff293947:0xffe4ebf2,12,false));
        input.setPadding(px(14),px(10),px(14),px(10));
        form.addView(input,new LinearLayout.LayoutParams(-1,-2));
        builder("Conectar lista M3U").setView(form).setPositiveButton("Conectar",(d,b)->{
            try{
                String url=input.getText().toString().trim();
                URI uri=new URI(url);
                if(!("https".equalsIgnoreCase(uri.getScheme())||"http".equalsIgnoreCase(uri.getScheme()))||uri.getHost()==null||uri.getFragment()!=null)throw new Exception();
                if("http".equalsIgnoreCase(uri.getScheme()))message("Atenção: HTTP não usa criptografia.");
                String sealed=iptvSeal(new JSONObject().put("url",url).toString());
                iptvGeneration++;
                prefs.edit().putString("iptvM3uCredentials",sealed).remove("iptvM3uTime").remove("iptvM3uCache").apply();
                clearIptvIndex();
                syncM3u(true);
            }catch(Exception ex){message("Use uma URL M3U/M3U8 HTTP ou HTTPS válida. Android 6 ou superior necessário.");}
        }).setNegativeButton("Cancelar",null).show();
    }
    static String m3uAttr(String line,String name){
        java.util.regex.Matcher m=java.util.regex.Pattern.compile(name+"=\"([^\"]*)\"",java.util.regex.Pattern.CASE_INSENSITIVE).matcher(line);
        return m.find()?m.group(1).trim():"";
    }
    static int m3uKind(String group,String title,String streamUrl){
        String g=(group+" "+title).toLowerCase(Locale.ROOT);
        String u=streamUrl.toLowerCase(Locale.ROOT);
        if(u.contains("/series/")||g.contains("serie")||g.contains("série")||g.contains("temporada")||g.matches(".*\\bs\\d{1,2}e\\d{1,2}\\b.*")||g.matches(".*\\b\\d{1,2}x\\d{1,2}\\b.*"))return 2;
        return 1;
    }
    HttpURLConnection openM3uConnection(String url)throws Exception{
        String current=url;
        for(int hops=0;hops<5;hops++){
            HttpURLConnection c=(HttpURLConnection)new URL(current).openConnection();
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(45000);
            c.setRequestProperty("User-Agent","OrbTV/1.2");
            int code=c.getResponseCode();
            if(code==301||code==302||code==303||code==307||code==308){
                String loc=c.getHeaderField("Location");c.disconnect();
                if(loc==null||loc.isEmpty())throw new IOException("Redirect vazio");
                current=new URL(new URL(current),loc).toString();
                continue;
            }
            if(code<200||code>=300){c.disconnect();throw new IOException("HTTP "+code);}
            return c;
        }
        throw new IOException("Muitos redirecionamentos");
    }
    Pick m3uPickFromRecord(JSONObject o,String pkg){
        int kind=o.optInt("kind",1);
        String title=o.optString("title","").trim();
        String id=o.optString("id","");
        String stream=o.optString("stream","");
        if((kind!=1&&kind!=2)||title.isEmpty()||id.isEmpty()||stream.isEmpty())return null;
        String key="vibe-iptv://m3u/"+kind+"/"+id;
        m3uStreams.put(key,stream);
        String art=o.optString("art","");
        Pick p=new Pick("IPTV",kind,title,key,art.isEmpty()?null:art);
        p.pkg=pkg;p.vertical=p.art;p.genres=o.optString("genres","");return p;
    }
    void syncM3u(boolean manual){
        if(!prefs.contains("iptvM3uCredentials")){if(manual)message("Conecte uma lista M3U primeiro");return;}
        if(iptvBusy){if(manual)message("Sincronização IPTV em andamento");return;}
        if(!manual&&System.currentTimeMillis()-prefs.getLong("iptvM3uTime",0)<CATALOG_TTL)return;
        iptvBusy=true;final int gen=iptvGeneration;if(manual)message("Consultando lista M3U…");
        iptvWorker.execute(()->{
            HttpURLConnection conn=null;
            try{
                JSONObject cfg=readProtected("iptvM3uCredentials");
                if(cfg==null)throw new SecurityException();
                String listUrl=cfg.getString("url");
                conn=openM3uConnection(listUrl);
                JSONArray cache=new JSONArray();
                final String pkg=installed.get("IPTV");
                final ArrayList<Pick> batch=new ArrayList<>();
                boolean sawHeader=false;
                long totalBytes=0;
                String pendingTitle="",pendingGroup="",pendingLogo="";
                boolean haveExtInf=false;
                int count=0;
                try(BufferedReader br=new BufferedReader(new InputStreamReader(conn.getInputStream(),StandardCharsets.UTF_8))){
                    String line;
                    while((line=br.readLine())!=null){
                        if(gen!=iptvGeneration||Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                        totalBytes+=line.length();
                        if(totalBytes>32*1024*1024)throw new IOException("Lista M3U muito grande");
                        line=line.trim();
                        if(line.isEmpty())continue;
                        if(line.startsWith("\uFEFF"))line=line.substring(1).trim();
                        if(line.startsWith("#EXTM3U")){sawHeader=true;continue;}
                        if(line.startsWith("#EXTINF")){
                            haveExtInf=true;
                            pendingLogo=m3uAttr(line,"tvg-logo");
                            if(!pendingLogo.startsWith("https://"))pendingLogo="";
                            pendingGroup=m3uAttr(line,"group-title");
                            int comma=line.lastIndexOf(',');
                            pendingTitle=comma>=0&&comma+1<line.length()?line.substring(comma+1).trim():"";
                            continue;
                        }
                        if(line.startsWith("#"))continue;
                        if(!line.startsWith("http://")&&!line.startsWith("https://"))continue;
                        if(!sawHeader&&!haveExtInf)continue;
                        if(count>=50000)break;
                        String title=pendingTitle.isEmpty()?("Canal "+(count+1)):pendingTitle;
                        int kind=m3uKind(pendingGroup,title,line);
                        String id=String.valueOf(Math.abs(line.hashCode()));
                        JSONObject rec=new JSONObject().put("kind",kind).put("id",id).put("title",title).put("art",pendingLogo).put("genres",pendingGroup).put("stream",line);
                        cache.put(rec);
                        Pick pick=m3uPickFromRecord(rec,pkg);
                        if(pick!=null){batch.add(pick);if(batch.size()>=200){publishIptvBatch(batch,gen);batch.clear();}}
                        count++;haveExtInf=false;pendingTitle="";pendingGroup="";pendingLogo="";
                    }
                }
                if(!sawHeader&&count==0)throw new IOException("Resposta não é uma lista M3U válida");
                if(!batch.isEmpty()){publishIptvBatch(batch,gen);batch.clear();}
                final String data=cache.toString();final int total=count;
                runOnUiThread(()->{
                    if(isDestroyed()||gen!=iptvGeneration)return;
                    if(total==0){
                        if(manual)message("Lista M3U vazia ou sem links HTTP válidos.");
                        return;
                    }
                    prefs.edit().putString("iptvM3uCache",data).putLong("iptvM3uTime",System.currentTimeMillis()).apply();
                    matchTicket++;confirmedIptv=Collections.emptyMap();
                    if(updateIptvButton!=null)updateIptvButton.run();
                    refreshServerIndex(searchIndex);
                    if(manual)message("M3U: "+total+" itens carregados");
                });
            }catch(Exception ex){
                String msg=ex.getMessage();
                final String reason=ex instanceof SecurityException?"Credencial M3U inválida":
                    ex instanceof java.net.SocketTimeoutException?"Tempo limite excedido":
                    ex instanceof java.net.UnknownHostException?"Servidor não encontrado":
                    (msg!=null&&!msg.isEmpty())?msg:"Falha ao baixar lista M3U";
                runOnUiThread(()->{if(manual&&gen==iptvGeneration&&!isDestroyed())message("M3U: "+reason);});
            }finally{
                if(conn!=null)conn.disconnect();
                iptvBusy=false;
            }
        });
    }
    Object iptvRequest(JSONObject cfg,String action)throws Exception{
        String url=cfg.getString("url")+"/player_api.php?username="+URLEncoder.encode(cfg.getString("user"),"UTF-8")+"&password="+URLEncoder.encode(cfg.getString("pass"),"UTF-8")+(action.isEmpty()?"":"&action="+action);
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(45000);
        try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(out.size()+n>64*1024*1024)throw new IOException();out.write(buf,0,n);}return new JSONTokener(out.toString("UTF-8")).nextValue();
        }finally{c.disconnect();}
    }
    void streamIptv(JSONObject cfg,String action,java.util.function.Consumer<JSONObject> accept)throws Exception{
        String url=cfg.getString("url")+"/player_api.php?username="+URLEncoder.encode(cfg.getString("user"),"UTF-8")+"&password="+URLEncoder.encode(cfg.getString("pass"),"UTF-8")+"&action="+action;
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(45000);
        try(InputStream in=c.getInputStream(); android.util.JsonReader reader=new android.util.JsonReader(new BufferedReader(new InputStreamReader(in,StandardCharsets.UTF_8)))){
            reader.beginArray();int count=0;
            while(reader.hasNext()){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                if(++count>500000)throw new IOException("IPTV catalog limit");
                if(reader.peek()!=android.util.JsonToken.BEGIN_OBJECT){reader.skipValue();continue;}
                JSONObject o=new JSONObject();reader.beginObject();
                while(reader.hasNext()){
                    String key=reader.nextName();android.util.JsonToken t=reader.peek();
                    if(t==android.util.JsonToken.STRING||t==android.util.JsonToken.NUMBER)o.put(key,reader.nextString());else reader.skipValue();
                }
                reader.endObject();accept.accept(o);
            }
            reader.endArray();
        }finally{c.disconnect();}
    }
    Pick cachedIptvPick(JSONObject o,String pkg){
        int kind=o.optInt("kind");String title=o.optString("title","").trim(),id=o.optString("id","");
        if((kind!=1&&kind!=2)||title.isEmpty()||!id.matches("[0-9]+"))return null;
        Pick p=new Pick("IPTV",kind,title,"vibe-iptv://"+kind+"/"+id,o.optString("art").isEmpty()?null:o.optString("art"));
        p.pkg=pkg;p.vertical=p.art;p.genres=o.optString("genres","");p.summary=o.optString("summary");p.fresh=o.optInt("fresh");p.castNames=o.optString("cast","");p.directorName=o.optString("director","");p.tmdb=o.optString("tmdb","");p.originalTitle=o.optString("original","");return p;
    }
    void publishIptvBatch(List<Pick> partial,int gen){
        final List<Pick> snapshot=new ArrayList<>(partial);
        runOnUiThread(()->{
            if(isDestroyed()||gen!=iptvGeneration)return;
            LinkedHashMap<String,Pick> merged=new LinkedHashMap<>();
            for(Pick p:serverSnapshot)merged.put(p.url,p);
            for(Pick p:snapshot)merged.put(p.url,p);
            serverSnapshot=new ArrayList<>(merged.values());
            ArrayList<Pick> next=new ArrayList<>();for(Pick p:searchIndex)if(!p.service.equals("IPTV"))next.add(p);
            next.addAll(serverSnapshot);searchIndex=next;
            if(refreshSearch!=null)refreshSearch.run();
        });
    }
    List<Pick> iptvCache(String pkg, java.util.function.Consumer<List<Pick>> progress){
        ArrayList<Pick> out=new ArrayList<>();
        try{
            JSONArray a=new JSONArray(prefs.getString("iptv39cache","[]"));
            for(int i=0;i<a.length();i++){
                JSONObject o=a.optJSONObject(i);if(o==null)continue;
                int kind=o.optInt("kind");String title=o.optString("title","").trim(),id=o.optString("id","");
                if((kind!=1&&kind!=2)||title.isEmpty()||!id.matches("[0-9]+"))continue;
                Pick p=new Pick("IPTV",kind,title,"vibe-iptv://"+kind+"/"+id,o.optString("art").isEmpty()?null:o.optString("art"));
                p.pkg=pkg;p.vertical=p.art;p.genres=o.optString("genres","");p.summary=o.optString("summary");p.fresh=o.optInt("fresh");
                p.castNames=o.optString("cast","");p.directorName=o.optString("director","");p.tmdb=o.optString("tmdb","");p.originalTitle=o.optString("original","");out.add(p);
                if(progress!=null && out.size()%200==0)progress.accept(new ArrayList<>(out));
            }
        }catch(Exception e){android.util.Log.w("VibeCatalog","IPTV cache could not be read");}
        try{
            JSONArray m=new JSONArray(prefs.getString("iptvM3uCache","[]"));
            for(int i=0;i<m.length();i++){
                JSONObject o=m.optJSONObject(i);if(o==null)continue;
                Pick p=m3uPickFromRecord(o,pkg);
                if(p!=null){out.add(p);if(progress!=null&&out.size()%200==0)progress.accept(new ArrayList<>(out));}
            }
        }catch(Exception e){android.util.Log.w("VibeCatalog","M3U cache could not be read");}
        return out;
    }
    void clearIptvIndex(){
        serverJob++;serverSnapshot=Collections.emptyList();m3uStreams.clear();
        matchTicket++;confirmedIptv=Collections.emptyMap();if(updateIptvButton!=null)updateIptvButton.run();
        ArrayList<Pick> remaining=new ArrayList<>(searchIndex);remaining.removeIf(p->p.service.equals("IPTV"));
        searchIndex=buildIndex(installed,remaining);invalidateRows();request++;rowGeneration++;
        if(refreshSearch!=null)refreshSearch.run();deferRefresh();
    }
    boolean iptvCacheEmpty(){return prefs.getString("iptv39cache","[]").length()<=2&&prefs.getString("iptvM3uCache","[]").length()<=2;}
    void syncIptv(boolean manual){
        if(!prefs.contains("iptv39credentials")){
            if(prefs.contains("iptvM3uCredentials")){syncM3u(manual);return;}
            if(manual)message("Conecte o servidor IPTV primeiro");return;
        }
        if(iptvBusy){if(manual)message("Sincronização IPTV em andamento");return;}
        if(!manual&&System.currentTimeMillis()-prefs.getLong("iptv39time",0)<CATALOG_TTL)return;
        iptvBusy=true;final int gen=iptvGeneration;if(manual)message("Consultando catálogo IPTV…");
        iptvWorker.execute(()->{try{
            JSONObject cfg=iptvCredentials();JSONObject auth=(JSONObject)iptvRequest(cfg,"");if(auth.getJSONObject("user_info").optInt("auth",0)!=1)throw new SecurityException();
            JSONArray cache=new JSONArray();final String pkg=installed.get("IPTV");final ArrayList<Pick> batch=new ArrayList<>();
            for(int k=1;k<=2;k++){
                final int kind=k;
                streamIptv(cfg,kind==1?"get_vod_streams":"get_series",o->{
                    if(gen!=iptvGeneration)return;
                    try{String title=o.optString("name").trim(),id=o.optString(kind==1?"stream_id":"series_id");if(title.isEmpty()||!id.matches("[0-9]+"))return;
                    String art=o.optString(kind==1?"stream_icon":"cover");if(!art.startsWith("https://")||art.contains(cfg.getString("pass"))||art.contains(cfg.getString("user")))art="";
                    int fresh=0;String date=o.optString("releaseDate",o.optString("release_date"));if(date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))fresh=Integer.parseInt(date.replace("-",""));
                    JSONObject record=new JSONObject().put("kind",kind).put("id",id).put("title",title).put("art",art).put("genres",o.optString("genre",o.optString("genres",""))).put("summary",o.optString("plot")).put("cast",o.optString("cast","")).put("director",o.optString("director","")).put("fresh",fresh).put("tmdb",o.optString("tmdb_id",o.optString("tmdb"))).put("original",o.optString("original_name",o.optString("original_title")));
                    cache.put(record);Pick pick=cachedIptvPick(record,pkg);if(pick!=null){batch.add(pick);if(batch.size()>=200){publishIptvBatch(batch,gen);batch.clear();}}
                    }catch(org.json.JSONException e){throw new IllegalStateException(e);}
                });
                if(!batch.isEmpty()){publishIptvBatch(batch,gen);batch.clear();}
            }
            final String data=cache.toString();final int count=cache.length();
            runOnUiThread(()->{
                if(isDestroyed()||gen!=iptvGeneration)return;
                if(count==0&&!iptvCacheEmpty()){
                    if(manual)message("IPTV retornou zero títulos. Catálogo anterior preservado.");
                    return;
                }
                if(data.equals(prefs.getString("iptv39cache",""))&&!serverSnapshot.isEmpty()){
                    serverStamp=System.currentTimeMillis();prefs.edit().putLong("iptv39time",serverStamp).apply();indexServer(serverSnapshot,searchIndex);
                    if(manual)message("IPTV: "+count+" títulos • catálogo atualizado");
                    return;
                }
                prefs.edit().putString("iptv39cache",data).putLong("iptv39time",System.currentTimeMillis()).apply();
                matchTicket++;confirmedIptv=Collections.emptyMap();
                if(updateIptvButton!=null)updateIptvButton.run();
                refreshServerIndex(searchIndex);
                if(manual)message("IPTV: "+count+" títulos sincronizados");
            });
        }catch(Exception ex){final String reason=ex instanceof SecurityException?"Autenticação recusada":ex instanceof java.net.SocketTimeoutException?"Tempo limite excedido":ex instanceof java.net.UnknownHostException?"Servidor não encontrado":ex instanceof org.json.JSONException||ex instanceof ClassCastException?"Resposta incompatível com Xtream Codes":"Falha de conexão ou resposta HTTP";runOnUiThread(()->{if(manual&&gen==iptvGeneration&&!isDestroyed())message("IPTV: "+reason+". Cache preservado.");});}finally{iptvBusy=false;}});
    }

    void settings(){
        String[] themes={"Claro","Escuro","Dinâmico"};
        dialog("OrbTV",new String[]{"Tema · "+themes[prefs.getInt("theme",2)],"Cidade do clima · "+city(),
            "Relógio","Temperatura","Tela inicial padrão","Configurações do Android","Saída de áudio","Recomendações","Aplicativos ocultos","IPTV","Token do TMDB"},i->{
            if(i==10){tmdbTokenDialog();return;}
            if(i==9){iptvMenu();return;}
            if(i==0)dialog("Tema",themes,j->{prefs.edit().putInt("theme",j).apply();paint();});
            if(i==1)cityMenu();
            if(i==2)dialog("Relógio",new String[]{"24 horas","12 horas"},j->{
                prefs.edit().putBoolean("12",j==1).apply();time();
            });
            if(i==3)dialog("Temperatura",new String[]{"Celsius","Fahrenheit"},j->{
                prefs.edit().putBoolean("F",j==1).apply();refresh();
            });
            if(i==8)manageHidden();if(i==7)historySettings();if(i==6)nest(); if(i==4)homeSettings(); if(i==5)open(new Intent(Settings.ACTION_SETTINGS));
        });
    }
    String city(){return prefs.getString("city","Igarassu · PE");}
    void choose(String name,String coords){
        prefs.edit().putString("city",name).putString("coords",coords).remove("cache").apply();
        refresh();
    }
    void cityMenu(){
        dialog("Cidade do clima",new String[]{"Igarassu · PE","Buscar outra cidade","Atualizar agora"},i->{
            if(i==0)choose("Igarassu · PE","-7.834,-34.906");
            if(i==2)refresh();
            if(i!=1)return;
            EditText input=new EditText(this);input.setSingleLine(true);input.setHint("Nome da cidade");
            builder("Buscar cidade").setView(input).setPositiveButton("Buscar",(d,b)->{
                String q=input.getText().toString().trim();
                if(q.length()<2){message("Digite o nome da cidade");return;}
                io.execute(()->{
                    try{
                        JSONArray arr=json("https://geocoding-api.open-meteo.com/v1/search?language=pt&count=12&name="+URLEncoder.encode(q,"UTF-8")).getJSONArray("results");
                        String[] names=new String[arr.length()],coords=new String[arr.length()];
                        for(int j=0;j<arr.length();j++){
                            JSONObject item=arr.getJSONObject(j);
                            names[j]=item.getString("name")+" · "+item.optString("admin1")+" · "+item.optString("country_code");
                            coords[j]=item.getDouble("latitude")+","+item.getDouble("longitude");
                        }
                        runOnUiThread(()->{if(!isFinishing()&&!isDestroyed())dialog("Escolha a cidade",names,j->choose(names[j],coords[j]));});
                    }catch(Exception ex){runOnUiThread(()->message("Cidade não encontrada ou sem conexão"));}
                });
            }).setNegativeButton("Cancelar",null).show();
        });
    }
    JSONObject json(String url)throws Exception{
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        c.setConnectTimeout(7000);c.setReadTimeout(8000);
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(c.getInputStream(),"UTF-8"))){
            StringBuilder b=new StringBuilder();String line;
            while((line=reader.readLine())!=null)b.append(line);
            return new JSONObject(b.toString());
        }finally{c.disconnect();}
    }
    String icon(int code,boolean day){
        return code==0?(day?"☀":"☾"):code<=2?"⛅":code<=48?"☁":code>=95?"⚡":"☂";
    }
    final HashMap<String,Bitmap> weatherGlyphs=new HashMap<>();
    Bitmap weatherBitmap(int code,boolean day,int sizePx){
        int kind=code==0?(day?0:1):code<=2?2:code<=48?3:code>=95?5:4;
        String key=kind+"|"+sizePx;
        Bitmap cached=weatherGlyphs.get(key);
        if(cached!=null&&!cached.isRecycled())return cached;
        int s=Math.max(12,sizePx);
        Bitmap bmp=Bitmap.createBitmap(s,s,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(bmp);
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        float u=s/24f;
        // 0=sun, 1=moon, 2=partly cloudy, 3=cloud, 4=rain, 5=storm
        if(kind==0||kind==2){
            float sx=kind==0?12f*u:9.5f*u, sy=kind==0?12f*u:9.5f*u, sr=kind==0?5.2f*u:4.2f*u;
            p.setStyle(Paint.Style.FILL);p.setColor(0xffffb830);
            c.drawCircle(sx,sy,sr,p);
            if(kind==0){
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(Math.max(1.2f,1.8f*u));p.setStrokeCap(Paint.Cap.ROUND);
                for(int i=0;i<8;i++){
                    double a=i*Math.PI/4.0;
                    c.drawLine(sx+(float)Math.cos(a)*7.6f*u,sy+(float)Math.sin(a)*7.6f*u,
                        sx+(float)Math.cos(a)*10.1f*u,sy+(float)Math.sin(a)*10.1f*u,p);
                }
            }
        }
        if(kind==1){
            p.setStyle(Paint.Style.FILL);p.setColor(0xff9bbcff);
            c.drawCircle(12f*u,12f*u,6.5f*u,p);
            p.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR));
            c.drawCircle(15f*u,9.5f*u,5.5f*u,p);
            p.setXfermode(null);
        }
        if(kind>=2){
            float oy=kind==4||kind==5?-1.5f*u:kind==2?2.2f*u:0.5f*u;
            p.setStyle(Paint.Style.FILL);
            p.setColor(kind==3?0xffc8d3e3:kind>=4?0xffa9b8cf:0xffe8eef7);
            c.drawCircle(9f*u,12.5f*u+oy,4.2f*u,p);
            c.drawCircle(13.5f*u,10.5f*u+oy,5.1f*u,p);
            c.drawCircle(17.5f*u,13.2f*u+oy,3.6f*u,p);
            c.drawRoundRect(new RectF(5.6f*u,12.2f*u+oy,21.0f*u,16.8f*u+oy),3f*u,3f*u,p);
        }
        if(kind==4){
            p.setStyle(Paint.Style.STROKE);p.setColor(0xff4fa8ff);
            p.setStrokeWidth(Math.max(1.2f,1.8f*u));p.setStrokeCap(Paint.Cap.ROUND);
            c.drawLine(9.5f*u,17.2f*u,8.3f*u,20.5f*u,p);
            c.drawLine(13.5f*u,17.2f*u,12.3f*u,20.5f*u,p);
            c.drawLine(17.5f*u,17.2f*u,16.3f*u,20.5f*u,p);
        }
        if(kind==5){
            Path bolt=new Path();
            bolt.moveTo(13.6f*u,15.5f*u);bolt.lineTo(10.6f*u,19.4f*u);
            bolt.lineTo(13.0f*u,19.4f*u);bolt.lineTo(11.4f*u,22.8f*u);
            bolt.lineTo(15.8f*u,18.2f*u);bolt.lineTo(13.4f*u,18.2f*u);bolt.close();
            p.setStyle(Paint.Style.FILL);p.setColor(0xffffd23f);
            c.drawPath(bolt,p);
        }
        weatherGlyphs.put(key,bmp);
        return bmp;
    }
    android.text.SpannableString weatherIconSpan(int code,boolean day,int sizePx){
        android.text.SpannableString s=new android.text.SpannableString(" ");
        BitmapDrawable d=new BitmapDrawable(getResources(),weatherBitmap(code,day,sizePx));
        d.setBounds(0,0,sizePx,sizePx);
        s.setSpan(new android.text.style.ImageSpan(d,android.text.style.ImageSpan.ALIGN_BOTTOM),0,1,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }
    String degree(double c){return Math.round(prefs.getBoolean("F",false)?c*1.8+32:c)+"°";}
    boolean render(String raw,boolean offline){
        try{
            JSONObject obj=new JSONObject(raw),now=obj.getJSONObject("current"),daily=obj.getJSONObject("daily"),hourly=obj.getJSONObject("hourly");
            String t=degree(now.getDouble("temperature_2m"))+(prefs.getBoolean("F",false)?"F":"C");
            String info="↓ "+degree(daily.getJSONArray("temperature_2m_min").getDouble(0))+
                "    ↑ "+degree(daily.getJSONArray("temperature_2m_max").getDouble(0))+
                "    ·    "+now.getInt("relative_humidity_2m")+"%";
            android.text.SpannableStringBuilder tempText=new android.text.SpannableStringBuilder();
            tempText.append(weatherIconSpan(now.getInt("weather_code"),now.getInt("is_day")==1,px(22))).append(" ").append(t);
            temp.setText(tempText);
            details.setText(offline?"Última leitura · "+now.getString("time").substring(11):info);
            place.setText(city());
            int first=Integer.parseInt(now.getString("time").substring(11,13));
            for(int i=0;i<6;i++){
                int k=first+i;
                android.text.SpannableStringBuilder slot=new android.text.SpannableStringBuilder();
                slot.append(hourly.getJSONArray("time").getString(k).substring(11,13)).append("h\n");
                slot.append(weatherIconSpan(hourly.getJSONArray("weather_code").getInt(k),hourly.getJSONArray("is_day").getInt(k)==1,px(18)));
                slot.append("\n").append(degree(hourly.getJSONArray("temperature_2m").getDouble(k)));
                hours[i].setText(slot);
            }
            return true;
        }catch(Exception ex){return false;}
    }
    void refresh(){
        int id=++generation;
        nextWeather=android.os.SystemClock.elapsedRealtime()+3600000L;
        String[] xy=prefs.getString("coords","-7.834,-34.906").split(",");
        if(!render(prefs.getString("cache",""),true)){
            temp.setText("—");place.setText(city());for(TextView t:hours)t.setText("·");
        }
        details.setText("Atualizando clima…");
        io.execute(()->{
            String result="";
            try{result=json("https://api.open-meteo.com/v1/forecast?latitude="+xy[0]+"&longitude="+xy[1]+
                "&current=temperature_2m,relative_humidity_2m,weather_code,is_day&daily=temperature_2m_min,temperature_2m_max,weather_code&hourly=temperature_2m,weather_code,is_day&timezone=auto&forecast_days=7").toString();}
            catch(Exception ignored){}
            String raw=result;
            runOnUiThread(()->{
                if(id!=generation||isDestroyed())return;
                if(render(raw,false))prefs.edit().putString("cache",raw).apply();
                else{
                    nextWeather=android.os.SystemClock.elapsedRealtime()+120000;
                    if(!render(prefs.getString("cache",""),true))details.setText("Clima indisponível");
                }
                if(refreshDashboard!=null)refreshDashboard.run();
            });
        });
    }
    void time(){
        if(clock==null||date==null)return;
        if(!clockSource.hasReference()){clock.setText("--:--");date.setText("Ajuste a data e a hora");return;}
        Date now=orbDate();
        clock.setText(new SimpleDateFormat(prefs.getBoolean("12",false)?"h:mm a":"HH:mm",pt).format(now));
        boolean am=prefs.getBoolean("12",false);
        clock.setTextSize(0,px(am?14:16));
        FrameLayout.LayoutParams dl=(FrameLayout.LayoutParams)date.getLayoutParams();
        dl.leftMargin=w/20+px(am?84:56);date.setLayoutParams(dl);
        String day=new SimpleDateFormat("EEEE",pt).format(now).replace("-feira", "");
        String month=new SimpleDateFormat("MMMM",pt).format(now);
        date.setText(day.substring(0,1).toUpperCase(pt)+day.substring(1)+", "+new SimpleDateFormat("d",pt).format(now)+" de "+month.substring(0,1).toUpperCase(pt)+month.substring(1));
    }
    final Runnable clockTick=new Runnable(){public void run(){
        if(!foreground||isDestroyed()||clock==null)return;
        root.removeCallbacks(this);
        clockSource.refreshIfDue();time();
        if(dark()!=night)paint();
        root.postDelayed(this,OrbClockState.nextMinute(orbNow()));
    }};
    void refreshClock(){if(foreground&&clock!=null&&root!=null&&!isDestroyed())clockTick.run();}
    Runnable tick=new Runnable(){public void run(){
        if(!foreground||isDestroyed())return;
        root.removeCallbacks(this);
        if(android.os.SystemClock.elapsedRealtime()>=nextWeather)refresh();syncAccount();
        if(loaded&&System.currentTimeMillis()>=nextCatalogRefresh){nextCatalogRefresh=System.currentTimeMillis()+CATALOG_TTL;homeDirty=true;deferRefresh();}
        if(loaded)syncVideosIfDue();checkUpdate(false);
        if(mode==0&&detail==null&&extraPage==null&&widgetState==0)updateWidgets(true);
        root.postDelayed(this,60000L);
    }};
    @Override protected void onResume(){super.onResume();foreground=true;if(clockSource!=null)clockSource.start();resumed=new java.lang.ref.WeakReference<>(this);if(pendingHome)resetHome("resume-home");schedule();android.util.Log.i("VibeNav","resume page="+mode);if(clock!=null){restoreHomeSurface();clockTick.run();tick.run();if(needsRefresh&&detail==null)deferRefresh();else if(loaded&&System.currentTimeMillis()-lastAppScan>30000L)deferRefresh();}}
    @Override protected void onPause(){if(clockSource!=null)clockSource.stop();root.removeCallbacks(clockTick);root.removeCallbacks(showRamLater);observeAgenda(false);root.removeCallbacks(agendaChanged);finishMove(false);if(resumed.get()==this)resumed.clear();foreground=false;root.removeCallbacks(rotate);accountEpoch++;if(events!=null)showFamily("");root.removeCallbacks(tick);root.removeCallbacks(refreshLater);super.onPause();}
    @Override protected void onDestroy(){if(clockSource!=null)clockSource.close();root.removeCallbacks(clockTick);root.removeCallbacks(showRamLater);root.removeCallbacks(offerMenu);root.removeCallbacks(expireTest);if(registeredHome)unregisterReceiver(homeReceiver);if(registeredPackages)unregisterReceiver(packageReceiver);root.removeCallbacks(rotate);root.removeCallbacks(tick);localEpoch++;rankSerial++;localSync.shutdownNow();localRank.shutdownNow();feedPool.shutdownNow();thumbPool.shutdownNow();videoGeneration++;finishPair();videoWorker.shutdownNow();iptvWorker.shutdownNow();catalogWorker.shutdownNow();cancelSearch();searchWorker.shutdownNow();discoveryWorker.shutdownNow();providerLogoWorker.shutdownNow();ageWorker.shutdownNow();rowWorker.shutdownNow();logoQueue.clear();logoPool.shutdownNow();heroPool.shutdownNow();artPool.shutdownNow();io.shutdownNow();updateWorker.shutdownNow();super.onDestroy();}

    TextView[] tabs=new TextView[3],hours=new TextView[6];
    String[] names={"Início","Filmes","Séries"};
    FrameLayout bar;
    int mode;volatile int request;
    void down(){if(!videoCards.isEmpty())videoCards.get(0).requestFocus();else if(!tiles.isEmpty())tiles.get(Math.min(selected,tiles.size()-1)).requestFocus();}
    void styleTabs(){
        glass(bar,22,false,false);
        for(int i=0;i<3;i++){
            TextView t=tabs[i]; if(t==null)continue;
            t.setBackground(box(lighterSurface(i==mode?ink:0),18,t.hasFocus()));
            t.setTextColor(i==mode?(night?Color.BLACK:Color.WHITE):ink);
        }
    }


    FrameLayout profile; ImageView portrait; TextView avatar,username,events,family,section;
    FrameLayout agenda;
    View[] nav;
    int offset,accountEpoch,start=0;
    volatile String account="",status="Selecione uma conta Google";
    final String read="android.permission.READ_CALENDAR";
    void dashboard(int margin){
        profile=new FrameLayout(this);
        avatar=label(14,"V");avatar.setGravity(Gravity.CENTER);
        avatar.setTypeface(Typeface.DEFAULT_BOLD);avatar.setTextColor(Color.WHITE);
        GradientDrawable circle=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xffc5416a,0xff5338ab});
        circle.setShape(GradientDrawable.OVAL);avatar.setBackground(circle);
        username=label(12,"Entrar");username.setTypeface(Typeface.DEFAULT_BOLD);
        portrait=new ImageView(this);portrait.setBackground(circle.mutate().getConstantState().newDrawable());
        portrait.setScaleType(ImageView.ScaleType.CENTER_CROP);portrait.setClipToOutline(true);
        portrait.setVisibility(View.GONE);
        add(profile,avatar,px(4),px(4),px(26),px(26));
        add(profile,portrait,px(4),px(4),px(26),px(26));
        add(profile,username,px(36),0,px(100),px(34));username.setSingleLine(true);username.setEllipsize(android.text.TextUtils.TruncateAt.END);
        add(root,profile,w-margin-px(34),px(20),px(34),px(34));resizeProfile();
        nav=new View[]{tabs[0],tabs[1],tabs[2],searchButton,profile};
        agenda=new FrameLayout(this);
        family=label(13,"AGENDA  /  FAMÍLIA");family.setLetterSpacing(.09f);
        events=label(13,"");events.setSingleLine(false);events.setMaxLines(2);events.setLineSpacing(px(5),1);
        add(agenda,family,px(16),px(6),px(256),px(20));
        add(agenda,events,px(16),px(25),px(256),px(46));
        add(root,agenda,w-margin-px(292),px(WIDGET_Y),px(292),px(76));agenda.setPivotX(0);agenda.setPivotY(0);
        for(View v:new View[]{profile,agenda}){
            v.setFocusable(true);
            v.setOnFocusChangeListener((a,on)->{
                if(on&&a==agenda&&widgetState!=1)goTop();
                glass(a,18,on,false);
                if(a==agenda)updateWidgets(true);else resizeProfile(true);
            });
        }
        profile.setOnClickListener(v->accountMenu());

        agenda.setOnClickListener(v->dashboardPage());
        ramCard=new FrameLayout(this);
        ramTitle=label(13,"RAM");ramTitle.setLetterSpacing(.09f);
        ramValue=label(18,"—");ramValue.setTypeface(Typeface.create("sans-serif-medium",0));
        ramHint=label(11,"Limpar caches");
        add(ramCard,ramTitle,px(16),px(6),px(152),px(20));
        add(ramCard,ramValue,px(16),px(26),px(152),px(26));
        add(ramCard,ramHint,px(16),px(52),px(152),px(18));
        add(root,ramCard,w-margin-px(184),px(WIDGET_Y),px(184),px(76));
        ramCard.setFocusable(true);ramCard.setVisibility(View.GONE);
        ramCard.setContentDescription("Consumo de memória RAM do OrbTV. Pressione OK para limpar caches.");
        ramCard.setOnFocusChangeListener((a,on)->{
            glass3D(a,18,on);
            a.setElevation(px(on?10:6));
            a.animate().cancel();
            a.animate().scaleX(on?1.035f:1f).scaleY(on?1.035f:1f).translationY(on?-px(2):0f)
                .setDuration(200).setInterpolator(new android.view.animation.PathInterpolator(.22f,.8f,.23f,1f)).start();
        });
        ramCard.setElevation(px(6));
        ramCard.setOnClickListener(v->cleanRamCaches());
        showFamily("");
    }
    FrameLayout ramCard;
    TextView ramTitle,ramValue,ramHint;
    static final long RAM_DELAY=10000L; // 10 segundos após o clima voltar ao formato original
    boolean ramReady=true;
    long lastRamRead=0L;
    boolean ramCleaning=false;
    boolean ramShown=false;
    final Runnable showRamLater=new Runnable(){public void run(){
        if(isDestroyed()||!foreground||detail!=null||extraPage!=null||mode!=0||widgetState!=0||!fullAgenda.isEmpty())return;
        ramReady=true;
        updateWidgets(true);
    }};
    /** Glassmorphism 3D: vidro fosco do OrbTV + reflexo diagonal, chanfro superior iluminado e sombra interna inferior. */
    void glass3D(View v,int r,boolean on){
        v.setBackground(new SurfaceGlass(v,r,on,false){
            final Paint extra=new Paint(Paint.ANTI_ALIAS_FLAG);
            final RectF rf=new RectF(),top=new RectF();
            Shader shadeBottom,shadeDiag,shadeTop;
            @Override protected void onBoundsChange(Rect b){
                super.onBoundsChange(b);
                if(b.isEmpty())return;
                float bw=b.width(),bh=b.height();
                shadeBottom=new LinearGradient(0,bh*.55f,0,bh,
                    new int[]{0x00000000,night?0x30000000:0x1a0a1830},null,Shader.TileMode.CLAMP);
                shadeDiag=new LinearGradient(0,0,bw*.65f,bh*.85f,
                    new int[]{on?0x44ffffff:0x2effffff,0x0cffffff,0x00000000},new float[]{0f,.38f,.78f},Shader.TileMode.CLAMP);
                shadeTop=new LinearGradient(0,0,0,bh*.5f,
                    new int[]{0x88ffffff,0x00ffffff},null,Shader.TileMode.CLAMP);
            }
            @Override public void draw(Canvas c){
                super.draw(c);
                Rect b=getBounds();
                if(b.isEmpty())return;
                rf.set(b);
                float rad=Math.min(radius,Math.min(rf.width(),rf.height())/2f);
                extra.setStyle(Paint.Style.FILL);
                if(shadeBottom!=null){extra.setShader(shadeBottom);c.drawRoundRect(rf,rad,rad,extra);}
                if(shadeDiag!=null){extra.setShader(shadeDiag);c.drawRoundRect(rf,rad,rad,extra);}
                if(shadeTop!=null){
                    extra.setStyle(Paint.Style.STROKE);
                    extra.setStrokeWidth(Math.max(1f,px(1.1f)));
                    top.set(rf);top.inset(px(1.5f),px(1.5f));
                    extra.setShader(shadeTop);
                    c.drawRoundRect(top,Math.max(0f,rad-px(1.5f)),Math.max(0f,rad-px(1.5f)),extra);
                }
                extra.setShader(null);
            }
        });
    }
    void styleRamText(){
        int textCol=ink!=0?ink:(night?0xfff4f6fc:0xff172437);
        int titleCol=accent!=0?accent:0xff8ab4ff;
        int sh=night?0x66000000:0x22ffffff;
        if(ramTitle!=null){ramTitle.setTextColor(titleCol);ramTitle.setShadowLayer(px(2),0,px(1),sh);}
        if(ramValue!=null){ramValue.setTextColor(textCol);ramValue.setShadowLayer(px(2),0,px(1),sh);}
        if(ramHint!=null){ramHint.setTextColor(textCol);ramHint.setAlpha(.78f);ramHint.setShadowLayer(px(2),0,px(1),sh);}
    }
    void animateRam(boolean show){
        if(ramCard==null)return;
        if(show){
            int margin=w/20;
            FrameLayout.LayoutParams rlp=(FrameLayout.LayoutParams)ramCard.getLayoutParams();
            int targetL=w-margin-px(184),targetT=px(WIDGET_Y),targetW=px(184),targetH=px(76);
            if(rlp.leftMargin!=targetL||rlp.topMargin!=targetT||rlp.width!=targetW||rlp.height!=targetH){
                rlp.leftMargin=targetL;rlp.topMargin=targetT;rlp.width=targetW;rlp.height=targetH;
                ramCard.setLayoutParams(rlp);
            }
            styleRamText();
            if(!(ramCard.getBackground() instanceof SurfaceGlass)||((SurfaceGlass)ramCard.getBackground()).focus!=ramCard.hasFocus()){
                glass3D(ramCard,18,ramCard.hasFocus());
            }
            ramCard.setElevation(px(ramCard.hasFocus()?10:6));
            ramCard.setPivotX(px(92));ramCard.setPivotY(px(38));
            if(!ramShown||ramCard.getVisibility()!=View.VISIBLE){
                ramShown=true;
                ramCard.animate().cancel();
                if(ramCard.getVisibility()!=View.VISIBLE){
                    ramCard.setVisibility(View.VISIBLE);
                    ramCard.setAlpha(0f);
                    ramCard.setScaleX(.90f);ramCard.setScaleY(.90f);
                    ramCard.setTranslationY(px(12));
                }
                ramCard.animate()
                    .alpha(1f).scaleX(ramCard.hasFocus()?1.035f:1f).scaleY(ramCard.hasFocus()?1.035f:1f).translationY(ramCard.hasFocus()?-px(2):0f)
                    .setDuration(380)
                    .setInterpolator(new android.view.animation.PathInterpolator(.22f,.8f,.23f,1f))
                    .start();
            }
            refreshRam(false);
        }else if(ramShown||ramCard.getVisibility()==View.VISIBLE){
            ramShown=false;
            if(ramCard.hasFocus())weather.requestFocus();
            ramCard.animate().cancel();
            ramCard.animate()
                .alpha(0f).scaleX(.90f).scaleY(.90f).translationY(px(12))
                .setDuration(260)
                .setInterpolator(new android.view.animation.PathInterpolator(.4f,0f,.2f,1f))
                .withEndAction(()->{if(!ramShown&&ramCard!=null)ramCard.setVisibility(View.GONE);})
                .start();
        }
    }
    View rightWidget(){
        if(agenda!=null&&agenda.isShown())return agenda;
        if(ramCard!=null&&ramCard.isShown())return ramCard;
        return null;
    }
    boolean ramAllowed(int state){
        return ramCard!=null&&state==0&&mode==0&&detail==null&&extraPage==null&&fullAgenda.isEmpty()&&ramReady;
    }
    String fmtMb(long mb){
        return mb>=1024?String.format(pt,"%.1f GB",mb/1024.0):mb+" MB";
    }
    long readAppPssKb(){
        try{
            android.os.Debug.MemoryInfo mi=new android.os.Debug.MemoryInfo();
            android.os.Debug.getMemoryInfo(mi);
            return mi.getTotalPss();
        }catch(Exception e){
            Runtime rt=Runtime.getRuntime();
            return Math.max(0L,(rt.totalMemory()-rt.freeMemory())/1024L);
        }
    }
    long readTotalRamMb(){
        try{
            android.app.ActivityManager am=(android.app.ActivityManager)getSystemService(ACTIVITY_SERVICE);
            android.app.ActivityManager.MemoryInfo sys=new android.app.ActivityManager.MemoryInfo();
            am.getMemoryInfo(sys);
            return Math.max(0L,sys.totalMem/(1024L*1024L));
        }catch(Exception e){return 0L;}
    }
    void refreshRam(boolean force){
        if(ramCard==null||ramValue==null)return;
        long now=System.currentTimeMillis();
        if(!force&&now-lastRamRead<15000L)return;
        lastRamRead=now;
        io.execute(()->{
            long pssMb=Math.round(readAppPssKb()/1024.0);
            long totalMb=readTotalRamMb();
            String text=totalMb>0?fmtMb(pssMb)+"  /  "+fmtMb(totalMb):fmtMb(pssMb);
            runOnUiThread(()->{
                if(!isDestroyed()&&ramValue!=null)ramValue.setText(text);
            });
        });
    }
    void cleanRamCaches(){
        if(ramCleaning)return;
        ramCleaning=true;
        if(ramHint!=null)ramHint.setText("Limpando caches…");
        long beforeKb=readAppPssKb();
        try{large.evictAll();}catch(Exception ignored){}
        try{logos.evictAll();}catch(Exception ignored){}
        try{artCache.evictAll();}catch(Exception ignored){}
        try{posters.evictAll();}catch(Exception ignored){}
        try{logoRetry.evictAll();}catch(Exception ignored){}
        savedGrid[1]=savedGrid[2]=null;
        System.gc();
        root.postDelayed(()->io.execute(()->{
            long afterKb=readAppPssKb();
            long freedMb=Math.max(0L,Math.round((beforeKb-afterKb)/1024.0));
            long nowMb=Math.round(afterKb/1024.0);
            long totalMb=readTotalRamMb();
            String text=totalMb>0?fmtMb(nowMb)+"  /  "+fmtMb(totalMb):fmtMb(nowMb);
            runOnUiThread(()->{
                ramCleaning=false;
                if(isDestroyed())return;
                if(ramValue!=null)ramValue.setText(text);
                if(ramHint!=null)ramHint.setText("Limpar caches");
                lastRamRead=System.currentTimeMillis();
                message(freedMb>0?"Caches limpos · "+freedMb+" MB liberados ("+fmtMb(nowMb)+" em uso)":"Caches limpos · "+fmtMb(nowMb)+" em uso");
            });
        }),350L);
    }
    void dashboardPage(){
        LinearLayout body=openExtra(agenda.hasFocus()?agenda:weather);
        LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);top.setClipChildren(false);
        body.addView(top,-1,px(48));
        TextView title=pageText(24,"Clima e agenda",pageInk());title.setTypeface(Typeface.create("sans-serif-medium",0));
        top.addView(title,new LinearLayout.LayoutParams(0,-1,1));
        TextView update=pageButton("↻");update.setContentDescription("Atualizar");update.setTextSize(0,px(25));
        top.addView(update,px(38),px(38));
        update.setOnClickListener(v->{refresh();checkFamily();if(refreshDashboard!=null)refreshDashboard.run();});
        LinearLayout columns=new LinearLayout(this);columns.setClipChildren(false);
        LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(-1,0,1);layout.topMargin=px(12);body.addView(columns,layout);
        LinearLayout left=pageColumn(),right=pageColumn();left.setClipChildren(false);right.setClipChildren(false);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);lp.rightMargin=px(22);
        columns.addView(left,lp);columns.addView(right,new LinearLayout.LayoutParams(0,-1,1));
        TextView now=pageText(36,"",pageInk()),info=pageText(15,"",pageMuted());
        LinearLayout hero=pageColumn();pageGlass(hero,20);hero.setPadding(px(20),px(13),px(20),px(13));
        left.addView(hero,-1,px(128));hero.addView(pageText(16,city(),pageMuted()),-1,px(25));
        hero.addView(now,-1,px(50));hero.addView(info,-1,px(25));
        left.addView(pageText(19,"Previsão para 7 dias",pageInk()),-1,px(48));
        LinearLayout forecast=new LinearLayout(this);forecast.setClipChildren(false);left.addView(forecast,-1,px(134));
        right.addView(pageText(21,"Agenda da família",pageInk()),-1,px(32));
        TextView state=pageText(13,"",pageMuted());state.setSingleLine(false);state.setMaxLines(2);right.addView(state,-1,px(40));
        LinearLayout days=new LinearLayout(this);days.setClipChildren(false);days.setGravity(Gravity.CENTER_VERTICAL);right.addView(days,-1,px(66));
        ScrollView eventsScroll=new ScrollView(this);eventsScroll.setPadding(px(3),px(6),px(3),px(6));
        eventsScroll.setVerticalScrollBarEnabled(false);
        LinearLayout entries=pageColumn();entries.setClipChildren(false);eventsScroll.addView(entries);
        right.addView(eventsScroll,new LinearLayout.LayoutParams(-1,0,1));
        final String[] selectedDay={""};
        Runnable renderEvents=()->{
            entries.removeAllViews();
            for(String event:fullAgenda.split("\n")){
                if(event.trim().isEmpty()||(!selectedDay[0].isEmpty()&&!event.startsWith(selectedDay[0])))continue;
                TextView card=pageText(15,event,pageInk());card.setSingleLine(false);card.setMaxLines(3);
                pageGlass(card,16);card.setPadding(px(16),px(11),px(16),px(11));card.setMinHeight(px(57));
                LinearLayout.LayoutParams ep=new LinearLayout.LayoutParams(-1,-2);ep.bottomMargin=px(9);entries.addView(card,ep);
            }
            if(entries.getChildCount()==0){
                TextView empty=pageText(15,"Nenhum evento disponível",pageMuted());
                pageGlass(empty,16);empty.setGravity(Gravity.CENTER);entries.addView(empty,-1,px(57));
            }
        };
        for(int i=0;i<7;i++){
            Calendar day=orbCalendar();day.add(Calendar.DATE,i);
            String key=new SimpleDateFormat("dd/MM",pt).format(day.getTime());
            TextView chip=pageButton(new SimpleDateFormat("EEE\ndd",pt).format(day.getTime()));
            chip.setSingleLine(false);chip.setMaxLines(2);chip.setTextSize(0,px(13));
            LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,px(52),1);
            if(i>0)cp.leftMargin=px(7);days.addView(chip,cp);
            chip.setOnClickListener(v->{
                selectedDay[0]=selectedDay[0].equals(key)?"":key;
                for(int n=0;n<days.getChildCount();n++){
                    TextView option=(TextView)days.getChildAt(n);
                    chooseChip(option,option==v&&!selectedDay[0].isEmpty());
                }
                renderEvents.run();eventsScroll.scrollTo(0,0);
            });
        }
        refreshDashboard=()->{
            now.setText(temp.getText());info.setText(details.getText());state.setText(status);
            forecast.removeAllViews();
            try{
                JSONObject daily=new JSONObject(prefs.getString("cache","")).getJSONObject("daily");
                JSONArray dates=daily.getJSONArray("time");
                SimpleDateFormat iso=new SimpleDateFormat("yyyy-MM-dd",Locale.US),weekday=new SimpleDateFormat("EEE",pt);
                for(int i=0;i<Math.min(7,dates.length());i++){
                    String day=dates.getString(i);
                    String[] values={weekday.format(iso.parse(day)),day.substring(8)+"/"+day.substring(5,7),
                        icon(daily.optJSONArray("weather_code")==null?3:daily.getJSONArray("weather_code").getInt(i),true),
                        degree(daily.getJSONArray("temperature_2m_max").getDouble(i)),
                        degree(daily.getJSONArray("temperature_2m_min").getDouble(i))};
                    LinearLayout card=pageColumn();card.setGravity(Gravity.CENTER);pageGlass(card,16);
                    LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,-1,1);
                    if(i>0)cp.leftMargin=px(6);forecast.addView(card,cp);
                    for(int j=0;j<values.length;j++){
                        TextView t=pageText(j==2?21:j==1?11:13,values[j],j==1||j==4?pageMuted():pageInk());
                        t.setGravity(Gravity.CENTER);
                        if(j==3)t.setTypeface(Typeface.DEFAULT_BOLD);
                        card.addView(t,-1,px(j==2?35:20));
                    }
                }
            }catch(Exception ignored){}
            if(forecast.getChildCount()==0){
                TextView empty=pageText(15,"Previsão indisponível",pageMuted());empty.setGravity(Gravity.CENTER);
                pageGlass(empty,18);forecast.addView(empty,-1,px(64));
            }
            renderEvents.run();
        };
        refreshDashboard.run();update.requestFocus();
    }
    String fullAgenda="";
    void showFamily(String text){
        if(detail!=null||extraPage!=null){fullAgenda=text;return;}
        boolean visible=!text.isEmpty();
        boolean ramShow=ramCard!=null&&!visible&&ramAllowed(widgetState);
        if(text.equals(fullAgenda)&&agenda.getVisibility()==(visible?View.VISIBLE:View.GONE)&&ramCard!=null&&ramCard.getVisibility()==(ramShow?View.VISIBLE:View.GONE))return;
        fullAgenda=text;
        if(!visible&&agenda.hasFocus())weather.requestFocus();
        if(visible&&ramCard!=null&&ramCard.hasFocus())agenda.requestFocus();
        agenda.setVisibility(visible?View.VISIBLE:View.GONE);
        events.setText(widgetState==1?text.split("\\n",2)[0]:text);
        FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)weather.getLayoutParams();
        lp.width=w-w/10-(visible?px(308):ramShow?px(200):0);
        if(widgetState!=1)weather.setLayoutParams(lp);
        for(int i=0;i<6;i++){
            hours[i].setVisibility(View.VISIBLE);
            FrameLayout.LayoutParams item=(FrameLayout.LayoutParams)hours[i].getLayoutParams();
            int step=(lp.width-px(170))/6;
            item.leftMargin=px(165)+step*i;item.width=step-px(3);hours[i].setLayoutParams(item);
        }
        if(widgetState>=0)updateWidgets(true);
    }
    void styleDashboard(){
        for(TextView t:new TextView[]{family,events,username})t.setTextColor(ink);

        family.setTextColor(accent);
        for(View v:new View[]{agenda,profile})glass(v,v==agenda&&widgetState==1?17:18,v.hasFocus(),false);
        styleRamText();
        if(ramCard!=null)glass3D(ramCard,18,ramCard.hasFocus());
        if(videoHeading!=null)videoHeading.setTextColor(ink);if(section!=null)section.setTextColor(ink);catalogColors();
    }
    boolean granted(String p){return checkCallingOrSelfPermission(p)==PackageManager.PERMISSION_GRANTED;}
    void chooseAccount(){
        if(Build.VERSION.SDK_INT>=23&&Build.VERSION.SDK_INT<26&&!granted("android.permission.GET_ACCOUNTS")){
            requestPermissions(new String[]{"android.permission.GET_ACCOUNTS"},50);return;
        }
        try{
            Intent chooser=AccountManager.newChooseAccountIntent(null,null,new String[]{"com.google"},false,"Escolha sua conta para o OrbTV",null,null,null);
            startActivityForResult(chooser,51);
        }catch(Exception ex){systemAccounts();}
    }
    void systemAccounts(){
        try{startActivity(new Intent(Settings.ACTION_SYNC_SETTINGS));}catch(Exception ex){open(new Intent(Settings.ACTION_SETTINGS));}
    }
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(req==953){importChannels(result==RESULT_OK&&data!=null?data.getData():null);return;}
        if(req==93&&result==RESULT_OK&&data!=null){importPhoto(data.getData());return;}
        if(req==51&&result==RESULT_OK&&data!=null){
            String name=data.getStringExtra(AccountManager.KEY_ACCOUNT_NAME);
            if(name!=null&&"com.google".equals(data.getStringExtra(AccountManager.KEY_ACCOUNT_TYPE))){
                prefs.edit().putString("chosen",name).putBoolean("out",false).apply();
                syncAccount();
            }
        }
    }
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] results){
        super.onRequestPermissionsResult(code,names,results);
        if(code==52){
            String user=pendingLocal;pendingLocal="";
            if(granted(read))useLocalFamily(user);else message("A permissão de leitura da agenda local não foi concedida.");
            return;
        }
        if(results.length==0||results[0]!=0){message("Acesso não autorizado");return;}
        if(code==50)chooseAccount();else syncAccount();
    }
    void accountMenu(){
        dialog(account.isEmpty()?"Perfil":username.getText().toString(),new String[]{"Conta","Aparência","Clima e agenda","Integrações","Preferências","Sistema"},i->{
            switch(i){
                case 0: profileAccountSection();break;
                case 1: dialog("Aparência",new String[]{"Tema","Personalizar perfil"},j->{if(j==0)dialog("Tema",new String[]{"Claro","Escuro","Dinâmico"},k->{prefs.edit().putInt("theme",k).apply();paint();});else localIdentity();});break;
                case 2: dialog("Clima e agenda",new String[]{"Cidade","Agenda da família","Temperatura","Relógio"},j->{if(j==0)cityMenu();if(j==1)familyMenu();if(j==2)dialog("Temperatura",new String[]{"Celsius","Fahrenheit"},k->{prefs.edit().putBoolean("F",k==1).apply();refresh();});if(j==3)clockMenu();});break;
                case 3: dialog("Integrações",new String[]{"YouTube","IPTV"},j->{if(j==0)youtubeMenu();else iptvMenu();});break;
                case 4: dialog("Preferências",new String[]{"Recomendações","Aplicativos ocultos"},j->{if(j==0)historySettings();else manageHidden();});break;
                case 5: systemMenu();break;
            }
        });
    }
    void clockMenu(){
        dialog("Relógio",new String[]{"24 horas","12 horas","Ajustar data e hora do OrbTV","Sincronizar horário agora","Data e hora do Android"},k->{
            if(k==0||k==1){prefs.edit().putBoolean("12",k==1).apply();refreshClock();}
            else if(k==2)adjustOrbClock();
            else if(k==3){clockSource.request(true);message("O relógio continua funcionando durante a sincronização");}
            else open(new Intent(Settings.ACTION_DATE_SETTINGS));
        });
    }
    void adjustOrbClock(){
        Calendar selected=orbCalendar();
        if(!clockSource.hasReference())selected.setTimeInMillis(clockSource.manualSeed());
        DatePickerDialog dates=new DatePickerDialog(this,(view,y,m,d)->{
            selected.set(y,m,d);
            new TimePickerDialog(this,(picker,hour,minute)->{
                selected.set(Calendar.HOUR_OF_DAY,hour);selected.set(Calendar.MINUTE,minute);
                selected.set(Calendar.SECOND,0);selected.set(Calendar.MILLISECOND,0);
                clockSource.setManual(selected.getTimeInMillis());message("Data e hora do OrbTV ajustadas");
            },selected.get(Calendar.HOUR_OF_DAY),selected.get(Calendar.MINUTE),!prefs.getBoolean("12",false)).show();
        },selected.get(Calendar.YEAR),selected.get(Calendar.MONTH),selected.get(Calendar.DAY_OF_MONTH));
        dates.getDatePicker().setMinDate(OrbClockState.MIN_UTC+86400000L);
        dates.getDatePicker().setMaxDate(OrbClockState.MAX_UTC-86400000L);
        dates.show();
    }
    final ExecutorService updateWorker=Executors.newSingleThreadExecutor();
    boolean checkingUpdate;
    void systemMenu(){
        dialog("Sistema · 1.1 Beta 68",new String[]{"Tela inicial padrão","Configurações do Android","Saída de áudio","Reiniciar launcher","Buscar atualizações","Atualizações automáticas: "+(prefs.getBoolean("autoUpdate66",false)?"Ativadas":"Desativadas"),"Repositório de atualizações"},j->{
            if(j==0)homeSettings();else if(j==1)open(new Intent(Settings.ACTION_SETTINGS));else if(j==2)nest();
            else if(j==3)builder("Reiniciar launcher?").setNegativeButton("Cancelar",null).setPositiveButton("Reiniciar",(d,k)->recreate()).show();
            else if(j==4)checkUpdate(true);else if(j==5){boolean on=!prefs.getBoolean("autoUpdate66",false);prefs.edit().putBoolean("autoUpdate66",on).apply();if(on)checkUpdate(true);else systemMenu();}
            else {EditText field=new EditText(this);field.setSingleLine(true);field.setHint("theusalbuquerque/orbtv");field.setText(prefs.getString("updateRepo66","theusalbuquerque/orbtv"));builder("Repositório GitHub").setView(field).setNegativeButton("Cancelar",null).setPositiveButton("Salvar",(d,k)->{String repo=field.getText().toString().trim().replaceFirst("^https://github\\.com/","").replaceFirst("/$","");if(!repo.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")){message("Repositório inválido");return;}prefs.edit().putString("updateRepo66",repo).remove("updateLast66").apply();systemMenu();}).show();}
        });
    }
    void checkUpdate(boolean manual){
        if(checkingUpdate)return;
        String repo=prefs.getString("updateRepo66","theusalbuquerque/orbtv");if(repo.trim().isEmpty())repo="theusalbuquerque/orbtv";final String releaseRepo=repo;
        long now=System.currentTimeMillis();if(!manual&&(!prefs.getBoolean("autoUpdate66",false)||now-prefs.getLong("updateLast66",0)<VibeUpdater.INTERVAL))return;
        checkingUpdate=true;prefs.edit().putLong("updateLast66",now).apply();if(manual)message("Buscando atualizações…");
        updateWorker.execute(()->{try{File f=VibeUpdater.fetch(this,releaseRepo);runOnUiThread(()->{checkingUpdate=false;if(isDestroyed())return;if(f==null){if(manual)message("Nenhuma atualização compatível encontrada");return;}if(!foreground){prefs.edit().remove("updateLast66").apply();return;}if(Build.VERSION.SDK_INT>=26&&!getPackageManager().canRequestPackageInstalls()){message("Autorize a instalação pelo OrbTV e busque novamente");open(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));prefs.edit().remove("updateLast66").apply();return;}updateWorker.execute(()->{try{VibeUpdater.install(this,f);}catch(Exception e){runOnUiThread(()->message("Não foi possível instalar a atualização"));}});});}catch(Exception e){runOnUiThread(()->{checkingUpdate=false;if(manual&&!isDestroyed())message("Falha ao buscar atualização: "+e.getMessage());});}});
    }
    void profileAccountSection(){
        boolean signed=!account.isEmpty();
        dialog("Conta",signed?new String[]{"Trocar conta","Adicionar conta","Gerenciar contas","Atualizar nome e foto","Sair"}:new String[]{"Entrar com Google","Adicionar conta","Gerenciar contas"},i->{
            if(i==0)chooseAccount();else if(i==1){prefs.edit().putBoolean("out",false).apply();try{startActivity(new Intent(Settings.ACTION_ADD_ACCOUNT).putExtra(Settings.EXTRA_ACCOUNT_TYPES,new String[]{"com.google"}));}catch(Exception ex){systemAccounts();}}
            else if(i==2)systemAccounts();else if(i==3)requestProfile(true);else if(i==4){prefs.edit().remove("familyUser").remove("chosen").putBoolean("out",true).apply();syncAccount();}
        });
    }
    boolean cloudFamily(){return !account.isEmpty()&&account.equals(prefs.getString("familyUser",""))&&prefs.getBoolean("familyCloud",false);}
    boolean enabled(){return !account.isEmpty()&&account.equals(prefs.getString("familyUser",""))&&(cloudFamily()||granted(read));}
    String feedbackOwner="",lastCheck="";
    void checkFamily(){
        feedbackOwner=account;lastCheck="";status="Consultando agenda Família…";
        message(status);syncAccount();
    }
    void familyReport(String label){
        builder("Agenda da família").setMessage(label+"\n\nSomente eventos da agenda Família nos próximos 7 dias. Eventos pessoais, privados, confidenciais e cancelados ficam ocultos. Sem eventos visíveis, o widget não aparece.")
            .setPositiveButton("Fechar",null).show();
    }
    void familyMenu(){
        dialog("Agenda da família",new String[]{"Conectar ao Google Agenda","Usar agenda local da TV","Atualizar agora","Desativar agenda","Ver estado da conexão"},i->{
            if(i==0){
                builder("Conectar ao Google Agenda").setMessage("O Google pede acesso de leitura aos calendários. O OrbTV consulta os eventos somente da agenda Família para mostrar os próximos 7 dias na TV. Eventos privados ficam ocultos.")
                    .setPositiveButton("Continuar",(d,j)->connectFamily()).setNegativeButton("Cancelar",null).show();
            }else if(i==1){
                useLocalFamily(account);
            }else if(i==2){
                if(!enabled()){message("Escolha primeiro uma fonte de agenda.");return;}
                checkFamily();
            }else if(i==4){
                familyReport(enabled()?status+lastCheck:"Nenhuma fonte ativa para este perfil.");
            }else{
                feedbackOwner="";lastCheck="";
                prefs.edit().remove("familyUser").remove("familyCloud").apply();syncAccount();message("Agenda desativada.");
            }
        });
    }
    static final String CAL_SCOPE="oauth2:https://www.googleapis.com/auth/calendar.readonly";
    String pendingLocal="";
    boolean calendarProvider(){
        return getPackageManager().resolveContentProvider(CalendarContract.AUTHORITY,0)!=null;
    }
    void useLocalFamily(String owner){
        if(owner.isEmpty()||!owner.equals(account))return;
        if(!calendarProvider()){familyReport("Esta TV não tem um provedor de agenda local.");return;}
        if(Build.VERSION.SDK_INT>=23&&!granted(read)){
            pendingLocal=owner;requestPermissions(new String[]{read},52);return;
        }
        prefs.edit().putString("familyUser",owner).putBoolean("familyCloud",false).apply();
        showFamily("");checkFamily();
    }
    void agendaFailure(String owner,Exception ex){
        if(isDestroyed()||isFinishing()||!owner.equals(account))return;
        android.util.Log.i("VibeAgenda","connect="+ex.getClass().getSimpleName()+" provider="+calendarProvider()+" read="+granted(read));
        if(ex instanceof android.accounts.OperationCanceledException){familyReport("O serviço de contas da TV cancelou a solicitação de acesso.");return;}
        String why=ex instanceof IOException?"Falha de comunicação com o Google. Confira a conexão da TV.":
            ex instanceof SecurityException?"O Google não concedeu ao OrbTV a leitura da agenda.":
            "O serviço de contas da TV não conseguiu autorizar a leitura do Google Agenda.";
        if(calendarProvider()&&granted(read)&&!cloudFamily()){useLocalFamily(owner);return;}
        AlertDialog.Builder prompt=builder("Agenda da família");
        if(calendarProvider()){
            prompt.setMessage(why+" Deseja consultar a agenda Família sincronizada nesta TV?")
                .setPositiveButton("Usar agenda local",(d,i)->useLocalFamily(owner)).setNegativeButton("Cancelar",null);
        }else prompt.setMessage(why+" Esta TV também não oferece uma agenda local. O login da TV e a permissão de leitura do OrbTV são independentes.")
            .setPositiveButton("Fechar",null);
        prompt.show();
    }
    void connectFamily(){
        message("Solicitando acesso de leitura ao Google Agenda…");
        String owner=account;
        try{
            AccountManager.get(this).getAuthToken(new Account(owner,"com.google"),CAL_SCOPE,null,this,f->{
                if(isDestroyed()||!owner.equals(account))return;
                try{
                    android.os.Bundle data=f.getResult();
                    if(data.getString(AccountManager.KEY_AUTHTOKEN)==null||!owner.equals(data.getString(AccountManager.KEY_ACCOUNT_NAME,owner)))throw new SecurityException();
                    prefs.edit().putString("familyUser",owner).putBoolean("familyCloud",true).apply();
                    showFamily("");checkFamily();
                }catch(Exception ex){agendaFailure(owner,ex);}
            },null);
        }catch(Exception ex){agendaFailure(owner,ex);}
    }
    JSONObject calendarGet(Uri uri,String token)throws Exception{
        HttpURLConnection c=(HttpURLConnection)new URL(uri.toString()).openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(5000);c.setReadTimeout(7000);
        c.setRequestProperty("Authorization","Bearer "+token);
        try{
            int code=c.getResponseCode();
            if(code==401){AccountManager.get(this).invalidateAuthToken("com.google",token);throw new SecurityException();}
            if(code==403)throw new SecurityException();
            if(code!=200)throw new IOException();
            StringBuilder raw=new StringBuilder();
            try(Reader in=new InputStreamReader(c.getInputStream(),"UTF-8")){
                char[] buf=new char[4096];int n;
                while((n=in.read(buf))!=-1){if(raw.length()+n>1500000)throw new IOException();raw.append(buf,0,n);}
            }
            return new JSONObject(raw.toString());
        }finally{c.disconnect();}
    }
    static boolean publicFamilyEvent(String visibility,String state){
        return !"private".equals(visibility)&&!"confidential".equals(visibility)&&!"cancelled".equals(state);
    }
    static String displayStart(String date,String stamp,TimeZone local)throws Exception{
        if(!date.isEmpty())return date.substring(8,10)+"/"+date.substring(5,7);
        String normalized=stamp.replaceFirst("[.][0-9]+","").replaceFirst("Z$","+0000").replaceFirst("([+-][0-9]{2}):([0-9]{2})$","$1$2");
        SimpleDateFormat in=new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ",Locale.US);
        SimpleDateFormat out=new SimpleDateFormat("dd/MM  HH:mm",Locale.US);out.setTimeZone(local);
        return out.format(in.parse(normalized));
    }
    String remoteFamily(String owner)throws Exception{
        android.os.Bundle data=AccountManager.get(this).getAuthToken(new Account(owner,"com.google"),CAL_SCOPE,null,false,null,null).getResult(12,TimeUnit.SECONDS);
        String token=data.getString(AccountManager.KEY_AUTHTOKEN);
        if(token==null||!owner.equals(data.getString(AccountManager.KEY_ACCOUNT_NAME,owner)))throw new SecurityException();
        String familyId=null,next="";
        do{
            Uri.Builder url=Uri.parse("https://www.googleapis.com/calendar/v3/users/me/calendarList").buildUpon()
                .appendQueryParameter("fields","nextPageToken,items(id,primary,summary,summaryOverride)").appendQueryParameter("maxResults","250");
            if(!next.isEmpty())url.appendQueryParameter("pageToken",next);
            JSONObject response=calendarGet(url.build(),token);next=response.optString("nextPageToken","");
            JSONArray entries=response.optJSONArray("items");
            for(int i=0;entries!=null&&i<entries.length();i++){
                JSONObject item=entries.getJSONObject(i);String id=item.optString("id","");
                if(!item.optBoolean("primary")&&(isFamily(id)||((id.endsWith("@group.calendar.google.com"))&&(plain(item.optString("summary")).equals("familia")||plain(item.optString("summary")).equals("family"))))){
                    if(familyId!=null&&!familyId.equals(id))throw new IllegalStateException();
                    familyId=id;
                }
            }
        }while(!next.isEmpty());
        if(familyId==null)throw new IllegalStateException();
        long now=orbNow();
        SimpleDateFormat utc=new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'",Locale.US);utc.setTimeZone(TimeZone.getTimeZone("UTC"));
        StringBuilder result=new StringBuilder();
        do{
            Uri.Builder url=Uri.parse("https://www.googleapis.com/calendar/v3/calendars").buildUpon().appendPath(familyId).appendPath("events")
                .appendQueryParameter("singleEvents","true").appendQueryParameter("orderBy","startTime")
                .appendQueryParameter("timeMin",utc.format(new Date(now))).appendQueryParameter("timeMax",utc.format(new Date(now+604800000L)))
                .appendQueryParameter("fields","nextPageToken,items(start,visibility,status,summary)");
            if(!next.isEmpty())url.appendQueryParameter("pageToken",next);
            JSONObject response=calendarGet(url.build(),token);next=response.optString("nextPageToken","");
            JSONArray items=response.optJSONArray("items");
            for(int i=0;items!=null&&i<items.length();i++){
                JSONObject event=items.getJSONObject(i);
                if(!publicFamilyEvent(event.optString("visibility"),event.optString("status")))continue;
                JSONObject start=event.optJSONObject("start");if(start==null)continue;
                String when;
                try{when=displayStart(start.optString("date",""),start.optString("dateTime",""),TimeZone.getDefault());}
                catch(Exception invalid){continue;}
                if(result.length()>0)result.append('\n');
                result.append(when).append("   •   ").append(event.optString("summary","Compromisso").replace('\n',' '));
            }
        }while(!next.isEmpty());
        return result.toString();
    }
    final Runnable agendaChanged=()->{if(foreground&&enabled()&&!cloudFamily())syncAccount();};
    final android.database.ContentObserver agendaObserver=new android.database.ContentObserver(new android.os.Handler(android.os.Looper.getMainLooper())){
        @Override public void onChange(boolean self){root.removeCallbacks(agendaChanged);root.postDelayed(agendaChanged,450);}
    };
    boolean observing;
    void observeAgenda(boolean on){
        if(on==observing)return;
        try{
            if(on)getContentResolver().registerContentObserver(CalendarContract.CONTENT_URI,true,agendaObserver);
            else getContentResolver().unregisterContentObserver(agendaObserver);
            observing=on;
        }catch(RuntimeException ignored){}
    }
    static String familySummary(String source,String text){
        int count=text.isEmpty()?0:text.split("\\n").length;
        return source+" · "+(count==0?"Nenhum evento visível em 7 dias":count==1?"1 evento da família":count+" eventos da família");
    }
    void syncAccount(){
        int epoch=++accountEpoch;
        String name="",choice=prefs.getString("chosen","");
        if(!prefs.getBoolean("out",false))try{
            Account[] accounts=AccountManager.get(this).getAccountsByType("com.google");
            for(Account a:accounts)if(choice.equals(a.name)||choice.isEmpty()&&accounts.length==1)name=a.name;
        }catch(Exception ignored){}
        if(!name.equals(account)){showFamily("");status="Atualizando";feedbackOwner="";lastCheck="";}
        if(!name.equals(account)||!profileInitialized){
            pages.clear();returnQuery=null;invalidateRows();if(!name.equals(account)){videoGeneration++;finishPair();ytSessionOwner="";ytSessionToken="";nextVideos=0;}account=name;initVideos();initProfile();if(loaded)apps();
        }
        observeAgenda(foreground&&enabled()&&!cloudFamily());
        if(!enabled()){showFamily("");return;}
        boolean cloud=cloudFamily();
        String user=name;
        io.execute(()->{
            String result="",info="Sem eventos em 7 dias";
            try{result=cloud?remoteFamily(user):readFamily(user);info=familySummary(cloud?"Google Agenda conectado":"Agenda local conectada",result);}
            catch(SecurityException|android.accounts.AuthenticatorException e){
                info=cloud?"Leitura do Google Agenda indisponível":"Permissão de leitura local ausente";
                android.util.Log.i("VibeAgenda","sync="+e.getClass().getSimpleName()+" provider="+calendarProvider()+" read="+granted(read));
                if(cloud&&calendarProvider()&&granted(read))try{
                    result=readFamily(user);info=familySummary("Google indisponível · Agenda local conectada",result);
                }catch(Exception ignored){info="Sem acesso ao Google e sem agenda Família local";}
            }
            catch(IllegalStateException e){info=cloud?"Agenda Família não encontrada":"Sem sincronização local. Conecte ao Google Agenda.";}
            catch(Exception e){info=cloud?"Falha ao consultar Google Agenda":"Agenda local indisponível. Conecte ao Google Agenda.";}
            String text=result,label=info;
            runOnUiThread(()->{if(epoch==accountEpoch&&foreground&&!isDestroyed()){
                android.util.Log.i("VibeAgenda","status="+label);status=label;showFamily(enabled()?text:"");if(refreshDashboard!=null)refreshDashboard.run();
                lastCheck="\nÚltima consulta às "+new SimpleDateFormat("HH:mm",pt).format(orbDate());
                if(user.equals(feedbackOwner)&&!user.isEmpty()&&!isFinishing()){
                    feedbackOwner="";familyReport(label+lastCheck);
                }
            }});
        });
    }
    String readFamily(String user)throws Exception{
        ContentResolver cr=getContentResolver();
        long id=-1;
        try(Cursor c=cr.query(CalendarContract.Calendars.CONTENT_URI,new String[]{"_id","ownerAccount","name"},
            "account_name=? AND account_type=? AND sync_events=1 AND visible=1",new String[]{user,"com.google"},null)){
            if(c==null)throw new IOException();
            while(c.moveToNext()){
                String owner=c.getString(1),name=c.getString(2);
                if((isFamily(owner)||isFamily(name))&&!user.equalsIgnoreCase(owner)&&!user.equalsIgnoreCase(name)){
                    if(id!=-1)throw new IllegalStateException();
                    id=c.getLong(0);
                }
            }
        }
        if(id<0)throw new IllegalStateException();
        long from=orbNow(),to=from+604800000L;
        Uri.Builder uri=CalendarContract.Instances.CONTENT_URI.buildUpon();
        ContentUris.appendId(uri,from-86400000L);ContentUris.appendId(uri,to+86400000L);
        StringBuilder out=new StringBuilder();
        try(Cursor c=cr.query(uri.build(),new String[]{"begin","title","allDay","calendar_id","end","accessLevel","eventStatus"},
            "calendar_id=?",new String[]{Long.toString(id)},"begin ASC")){
            if(c==null)throw new IOException();
            while(c.moveToNext()){
                if(c.getLong(3)!=id||c.getInt(5)==1||c.getInt(5)==2||c.getInt(6)==2)continue;
                boolean all=c.getInt(2)!=0;
                TimeZone local=TimeZone.getDefault();
                if(c.getLong(4)<=from+(all?local.getOffset(from):0)||c.getLong(0)>=to+(all?local.getOffset(to):0))continue;
                SimpleDateFormat fmt=new SimpleDateFormat(all?"dd/MM":"dd/MM  HH:mm",pt);
                if(all)fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
                if(out.length()>0)out.append('\n');
                out.append(fmt.format(new Date(c.getLong(0)))).append("   ·   ").append(c.isNull(1)?"Compromisso":c.getString(1).replace('\n',' '));
            }
        }
        return out.toString();
    }
    static boolean isFamily(String id){
        return id!=null&&id.matches("family[0-9]*@group[.]calendar[.]google[.]com");
    }

    final ExecutorService artPool=Executors.newFixedThreadPool(4);
    final ArrayList<FrameLayout> cards=new ArrayList<>();

    static class Pick {
        final String service,title,url,art;
        final int kind;
        String pkg,imdb,summary,genres,vertical,originalTitle,tmdb,castNames,directorName;int fresh;boolean extra,unconfirmed,sourceOnly;
        Pick sourceOnly(){sourceOnly=true;return this;}
        private String normalizedTitle;
        volatile Set<String> searchTags; volatile String searchTagCodes;
        String titleKey(){if(normalizedTitle==null)normalizedTitle=plain(title);return normalizedTitle;}
        Pick copy(){
            Pick p=new Pick(service,kind,title,url,art);
            p.pkg=pkg;p.imdb=imdb;p.summary=summary;p.genres=genres;p.vertical=vertical;
            p.originalTitle=originalTitle;p.tmdb=tmdb;p.fresh=fresh;p.extra=extra;p.unconfirmed=unconfirmed;p.sourceOnly=sourceOnly;
            p.castNames=castNames;p.directorName=directorName;p.normalizedTitle=normalizedTitle;return p;
        }
        Pick tagged(String tags){genres=tags;return this;}
        Pick dated(String id,int date){imdb="tt"+id;fresh=date;return this;}
        Pick(String s,int k,String t,String u){this(s,k,t,u,null);}
        Pick(String s,int k,String t,String u,String a){service=s;kind=k;title=t;url=u;art=a;}
    }
    static final String[] PROVIDER_PACKAGES={
        "com.netflix.ninja","com.netflix.mediaclient","com.disney.disneyplus",
        "com.hbo.hbonow","com.wbd.stream","com.hbo.hbomax",
        "com.globo.globotv","com.globo.globoplay","com.globo.globoplay.tv",
        "com.cbs.ca","com.cbs.ott","com.cbs.app","com.cbs.ca.androidtv",
        "com.amazon.amazonvideo.livingroom","com.amazon.avod.thirdpartyclient","com.amazon.firebat","com.amazon.avod",
        "com.apple.atve.androidtv.appletv","com.apple.atve.sony.appletv","com.apple.atve.android.appletv","com.apple.atve.amazon.appletv",
        "com.ottplay.ottplay","com.televizo.tv"
    };
    static boolean launchable(PackageManager pm,String pkg){
        try{return pm.getLeanbackLaunchIntentForPackage(pkg)!=null||pm.getLaunchIntentForPackage(pkg)!=null;}
        catch(RuntimeException e){return false;}
    }
    static String service(String pkg){
        switch(pkg){
            case "com.netflix.ninja":case "com.netflix.mediaclient":return "Netflix";
            case "com.disney.disneyplus":return "Disney+";
            case "com.hbo.hbonow":case "com.wbd.stream":case "com.hbo.hbomax":return "HBO Max";
            case "com.globo.globotv":case "com.globo.globoplay":case "com.globo.globoplay.tv":return "Globoplay";
            case "com.cbs.ca":case "com.cbs.ott":case "com.cbs.app":case "com.cbs.ca.androidtv":return "Paramount+";
            case "com.amazon.amazonvideo.livingroom":case "com.amazon.avod.thirdpartyclient":case "com.amazon.firebat":case "com.amazon.avod":return "Prime Video";
            case "com.ottplay.ottplay":case "com.televizo.tv":return "IPTV";
            case "com.apple.atve.androidtv.appletv":case "com.apple.atve.sony.appletv":case "com.apple.atve.android.appletv":case "com.apple.atve.amazon.appletv":return "Apple TV";
            default:return "";
        }
    }
    static Pick[] catalog(){
        return new Pick[]{
            new Pick("Netflix",1,"Peaky Blinders: O Homem Imortal","https://www.netflix.com/br/title/81319485").dated("15574124",20260300),
            new Pick("HBO Max",1,"Supergirl","https://www.hbomax.com/br/pt/movie/c9f565d4-be87-4f55-8a5d-6fa138b41c8f").dated("8814476",20260600),
            new Pick("Netflix",1,"Enola Holmes 3","https://www.netflix.com/br/title/81605886").dated("32278481",20260000),
            new Pick("Disney+",1,"Zootopia 2","https://www.disneyplus.com/pt-br/browse/entity-8f08a8df-8b2f-49e1-9130-1e842b90f185").dated("26443597",20260000),
            new Pick("HBO Max",2,"O Cavaleiro dos Sete Reinos","https://www.hbomax.com/br/pt/show/3507a932-eace-46ea-bfe1-638ae819fa12").dated("27497448",20260000),
            new Pick("Globoplay",2,"Quem Ama Cuida","https://globoplay.globo.com/quem-ama-cuida/t/zFyzyjBJVV/detalhes/").dated("42751057",20260000),
            new Pick("Prime Video",2,"Jovem Sherlock","https://www.primevideo.com/-/pt/detail/0OHZJ90LNM4KVKJXM4K15HDQJR").dated("8599532",20260000),
            new Pick("Paramount+",2,"Madison","https://www.intl.paramountplus.com/br/shows/the-madison/").dated("33204276",20260000),
            new Pick("Disney+",1,"Moana","https://www.disneyplus.com/pt-br/browse/entity-e8896bfa-1052-41f7-ae2e-00255d77cf05").dated("3521164",20160000),
            new Pick("Disney+",1,"Encanto","https://www.disneyplus.com/pt-br/browse/entity-328b0ec7-6e50-4ead-aa7f-c8bb92e6f08a").dated("2953050",20210000),
            new Pick("Disney+",2,"Loki","https://www.disneyplus.com/pt-br/browse/entity-8f8c5cbb-e5ba-4285-9e2c-86abcac9fd50").dated("9140554",20210000),
            new Pick("Disney+",2,"The Mandalorian","https://www.disneyplus.com/pt-br/browse/entity-422f6dcc-226f-44e7-98d4-22de69b31cf3").dated("8111088",20190000),
            new Pick("HBO Max",1,"Duna: Parte Dois","https://www.hbomax.com/br/pt/movie/f0a4f239-0b57-47e2-a39a-54fb96925e61").dated("15239678",20240000),
            new Pick("HBO Max",1,"Barbie","https://www.hbomax.com/br/pt/movie/80bc4915-c826-499f-9961-b422b17559b6").dated("1517268",20230000),
            new Pick("HBO Max",2,"The Last of Us","https://www.hbomax.com/br/pt/show/93ba22b1-833e-47ba-ae94-8ee7b9eefa9a").dated("3581920",20230000),
            new Pick("HBO Max",2,"A Casa do Dragão","https://www.hbomax.com/br/pt/show/c68e69d7-9317-428a-a615-cdf8fe5a2e06").dated("11198330",20220000),
            new Pick("Globoplay",2,"O Auto da Compadecida","https://globoplay.globo.com/o-auto-da-compadecida/t/C5RbgKhV5L/detalhes/").dated("0197139",19990000),
            new Pick("Globoplay",1,"Minha Mãe É uma Peça","https://globoplay.globo.com/v/8082772/").dated("2464018",20130000),
            new Pick("Globoplay",2,"Os Outros","https://globoplay.globo.com/os-outros/t/vbN21h5xX1/detalhes/").dated("24018168",20230000),
            new Pick("Paramount+",1,"Top Gun: Maverick","https://www.paramountplus.com/movies/video/Alcn0hcGx0HosdhcawKteH8DXh3RiOF7/").dated("1745960",20220000),
            new Pick("Paramount+",1,"Sonic 2","https://www.paramountplus.com/movies/video/NXFYTekfckCoKBmEoDZZOtMsiCIG3D0_/").dated("12412888",20220000),
            new Pick("Paramount+",2,"Tulsa King","https://www.intl.paramountplus.com/br/shows/tulsa-king/").dated("16358384",20220000),
            new Pick("Paramount+",2,"Dexter","https://www.intl.paramountplus.com/br/shows/dexter/").dated("0773262",20060000),
            new Pick("Prime Video",1,"Uma Ideia de Você","https://www.primevideo.com/-/pt/detail/0GOMWWJZ9N7U3TUWB6XRYSNKPS").dated("9466114",20240000),
            new Pick("Prime Video",1,"A Guerra do Amanhã","https://www.primevideo.com/-/pt/detail/0LDJ88I10ZI2Y3RR0BED2V6YQ5").dated("9777666",20210000),
            new Pick("Prime Video",2,"Fallout","https://www.primevideo.com/-/pt/detail/0HAQAA7JM43QWX0H6GUD3IOF70").dated("12637874",20240000),
            new Pick("Prime Video",2,"The Boys","https://www.primevideo.com/-/pt/detail/0T5B40FFNP4AOZZZNTIKQC5R57").dated("1190634",20190000),
            new Pick("Netflix",2,"Stranger Things","https://www.netflix.com/br/title/80057281").dated("4574334",20160000),
            new Pick("Netflix",1,"Enola Holmes","https://www.netflix.com/br/title/81277950").dated("7846844",20200000),
            new Pick("Netflix",2,"Wandinha","https://www.netflix.com/br/title/81231974").dated("13443470",20220000),
            new Pick("Netflix",1,"O Projeto Adam","https://www.netflix.com/br/title/81309354").dated("2463208",20220000),
            new Pick("Netflix",2,"Dark","https://www.netflix.com/br/title/80100172").dated("5753856",20170000),
            new Pick("Netflix",1,"Klaus","https://www.netflix.com/br/title/80183187").dated("4729430",20190000),
            new Pick("Netflix",2,"ONE PIECE","https://www.netflix.com/br/title/80217863").dated("11737520",20230000),
            new Pick("Netflix",1,"A Família Mitchell e a Revolta das Máquinas","https://www.netflix.com/br/title/81399614").dated("7979580",20210000),
            new Pick("Netflix",1,"Roma","https://www.themoviedb.org/find/tt7689960").dated("7689960",20180000).tagged("period drama"),
            new Pick("Netflix",1,"O Irlandês","https://www.themoviedb.org/find/tt1302006").dated("1302006",20190000).tagged("biography based_on_true_story crime drama"),
            new Pick("Netflix",1,"História de um Casamento","https://www.themoviedb.org/find/tt7653254").dated("7653254",20190000).tagged("romance drama"),
            new Pick("Netflix",1,"Não Olhe para Cima","https://www.themoviedb.org/find/tt11286314").dated("11286314",20210000).tagged("comedy science_fiction"),
            new Pick("Netflix",1,"Bird Box","https://www.themoviedb.org/find/tt2737304").dated("2737304",20180000).tagged("horror thriller"),
            new Pick("Netflix",1,"Resgate","https://www.themoviedb.org/find/tt8936646").dated("8936646",20200000).tagged("action thriller"),
            new Pick("Netflix",1,"Resgate 2","https://www.themoviedb.org/find/tt12263384").dated("12263384",20230000).tagged("action thriller"),
            new Pick("Netflix",1,"O Poço","https://www.themoviedb.org/find/tt8228288").dated("8228288",20190000).tagged("thriller science_fiction"),
            new Pick("Netflix",1,"A Sociedade da Neve","https://www.themoviedb.org/find/tt16277242").dated("16277242",20230000).tagged("based_on_true_story drama survival"),
            new Pick("Netflix",1,"Pinóquio de Guillermo del Toro","https://www.themoviedb.org/find/tt1488589").dated("1488589",20220000).tagged("animation fantasy"),
            new Pick("Netflix",1,"Nimona","https://www.themoviedb.org/find/tt19500164").dated("19500164",20230000).tagged("lgbtq animation fantasy adventure"),
            new Pick("Netflix",1,"A Fera do Mar","https://www.themoviedb.org/find/tt9288046").dated("9288046",20220000).tagged("animation adventure"),
            new Pick("Netflix",1,"Tick, Tick... Boom!","https://www.themoviedb.org/find/tt8721424").dated("8721424",20210000).tagged("based_on_true_story music drama biography"),
            new Pick("Netflix",1,"Ataque dos Cães","https://www.themoviedb.org/find/tt10293406").dated("10293406",20210000).tagged("lgbtq drama western"),
            new Pick("Netflix",1,"Nada de Novo no Front","https://www.themoviedb.org/find/tt1016150").dated("1016150",20220000).tagged("war drama"),
            new Pick("Netflix",1,"Glass Onion: Um Mistério Knives Out","https://www.themoviedb.org/find/tt11564570").dated("11564570",20220000).tagged("mystery comedy"),
            new Pick("Netflix",2,"The Crown","https://www.themoviedb.org/find/tt4786824").dated("4786824",20160000).tagged("biography based_on_true_story drama period"),
            new Pick("Netflix",2,"Bridgerton","https://www.themoviedb.org/find/tt8740790").dated("8740790",20200000).tagged("romance drama period"),
            new Pick("Netflix",2,"O Gambito da Rainha","https://www.themoviedb.org/find/tt10048342").dated("10048342",20200000).tagged("period drama"),
            new Pick("Netflix",2,"Round 6","https://www.themoviedb.org/find/tt10919420").dated("10919420",20210000).tagged("thriller drama survival"),
            new Pick("Netflix",2,"Heartstopper","https://www.themoviedb.org/find/tt10638036").dated("10638036",20220000).tagged("romance drama lgbtq"),
            new Pick("Netflix",2,"Sex Education","https://www.themoviedb.org/find/tt7767422").dated("7767422",20190000).tagged("comedy drama lgbtq"),
            new Pick("Netflix",2,"Arcane","https://www.themoviedb.org/find/tt11126994").dated("11126994",20210000).tagged("animation fantasy action"),
            new Pick("Netflix",2,"Black Mirror","https://www.themoviedb.org/find/tt2085059").dated("2085059",20110000).tagged("science_fiction thriller"),
            new Pick("Netflix",2,"The Witcher","https://www.themoviedb.org/find/tt5180504").dated("5180504",20190000).tagged("fantasy action adventure"),
            new Pick("Netflix",2,"Mindhunter","https://www.themoviedb.org/find/tt5290382").dated("5290382",20170000).tagged("based_on_true_story crime thriller drama"),
            new Pick("Netflix",2,"Narcos","https://www.themoviedb.org/find/tt2707408").dated("2707408",20150000).tagged("based_on_true_story crime drama"),
            new Pick("Netflix",2,"Ozark","https://www.themoviedb.org/find/tt5071412").dated("5071412",20170000).tagged("crime drama thriller"),
            new Pick("Netflix",2,"Alice in Borderland","https://www.themoviedb.org/find/tt10795658").dated("10795658",20200000).tagged("science_fiction thriller survival"),
            new Pick("Netflix",2,"Sandman","https://www.themoviedb.org/find/tt1751634").dated("1751634",20220000).tagged("fantasy drama"),
            new Pick("Netflix",2,"Cyberpunk: Mercenários","https://www.themoviedb.org/find/tt12590266").dated("12590266",20220000).tagged("animation anime science_fiction action"),
            new Pick("Netflix",2,"Castlevania","https://www.themoviedb.org/find/tt6517102").dated("6517102",20170000).tagged("animation fantasy horror"),
            new Pick("Disney+",1,"Frozen","https://www.themoviedb.org/find/tt2294629").dated("2294629",20130000).tagged("animation fantasy family"),
            new Pick("Disney+",1,"Frozen 2","https://www.themoviedb.org/find/tt4520988").dated("4520988",20190000).tagged("animation fantasy family"),
            new Pick("Disney+",1,"Divertida Mente","https://www.themoviedb.org/find/tt2096673").dated("2096673",20150000).tagged("animation comedy family"),
            new Pick("Disney+",1,"Divertida Mente 2","https://www.themoviedb.org/find/tt22022452").dated("22022452",20240000).tagged("animation comedy family"),
            new Pick("Disney+",1,"Viva: A Vida é uma Festa","https://www.themoviedb.org/find/tt2380307").dated("2380307",20170000).tagged("animation fantasy music"),
            new Pick("Disney+",1,"Soul","https://www.themoviedb.org/find/tt2948372").dated("2948372",20200000).tagged("animation fantasy music"),
            new Pick("Disney+",1,"Luca","https://www.themoviedb.org/find/tt12801262").dated("12801262",20210000).tagged("animation family fantasy"),
            new Pick("Disney+",1,"Red: Crescer é uma Fera","https://www.themoviedb.org/find/tt8097030").dated("8097030",20220000).tagged("animation comedy fantasy"),
            new Pick("Disney+",1,"WALL-E","https://www.themoviedb.org/find/tt0910970").dated("0910970",20080000).tagged("animation science_fiction romance"),
            new Pick("Disney+",1,"Ratatouille","https://www.themoviedb.org/find/tt0382932").dated("0382932",20070000).tagged("animation comedy family"),
            new Pick("Disney+",1,"Vingadores: Ultimato","https://www.themoviedb.org/find/tt4154796").dated("4154796",20190000).tagged("action science_fiction superhero"),
            new Pick("Disney+",1,"Pantera Negra","https://www.themoviedb.org/find/tt1825683").dated("1825683",20180000).tagged("action superhero adventure"),
            new Pick("Disney+",1,"Guardiões da Galáxia","https://www.themoviedb.org/find/tt2015381").dated("2015381",20140000).tagged("action science_fiction comedy"),
            new Pick("Disney+",2,"WandaVision","https://www.themoviedb.org/find/tt9140560").dated("9140560",20210000).tagged("fantasy drama superhero"),
            new Pick("Disney+",2,"Andor","https://www.themoviedb.org/find/tt9253284").dated("9253284",20220000).tagged("science_fiction adventure drama"),
            new Pick("Disney+",2,"Ahsoka","https://www.themoviedb.org/find/tt13622776").dated("13622776",20230000).tagged("science_fiction adventure"),
            new Pick("Disney+",2,"Cavaleiro da Lua","https://www.themoviedb.org/find/tt10234724").dated("10234724",20220000).tagged("action fantasy superhero"),
            new Pick("Disney+",2,"Gavião Arqueiro","https://www.themoviedb.org/find/tt10160804").dated("10160804",20210000).tagged("action adventure superhero"),
            new Pick("HBO Max",2,"Succession","https://www.themoviedb.org/find/tt7660850").dated("7660850",20180000).tagged("drama comedy"),
            new Pick("HBO Max",2,"Game of Thrones","https://www.themoviedb.org/find/tt0944947").dated("0944947",20110000).tagged("fantasy drama adventure"),
            new Pick("HBO Max",2,"Chernobyl","https://www.themoviedb.org/find/tt7366338").dated("7366338",20190000).tagged("based_on_true_story drama period"),
            new Pick("HBO Max",2,"Euphoria","https://www.themoviedb.org/find/tt8772296").dated("8772296",20190000).tagged("drama lgbtq"),
            new Pick("HBO Max",2,"The White Lotus","https://www.themoviedb.org/find/tt13406094").dated("13406094",20210000).tagged("drama comedy mystery"),
            new Pick("HBO Max",2,"True Detective","https://www.themoviedb.org/find/tt2356777").dated("2356777",20140000).tagged("crime mystery thriller"),
            new Pick("HBO Max",2,"Os Sopranos","https://www.themoviedb.org/find/tt0141842").dated("0141842",19990000).tagged("crime drama"),
            new Pick("HBO Max",2,"A Sete Palmos","https://www.themoviedb.org/find/tt0248654").dated("0248654",20010000).tagged("drama comedy"),
            new Pick("HBO Max",2,"Barry","https://www.themoviedb.org/find/tt5348176").dated("5348176",20180000).tagged("crime comedy drama"),
            new Pick("HBO Max",2,"Pacificador","https://www.themoviedb.org/find/tt13146488").dated("13146488",20220000).tagged("action comedy superhero"),
            new Pick("Prime Video",2,"Invencível","https://www.themoviedb.org/find/tt6741278").dated("6741278",20210000).tagged("animation action superhero"),
            new Pick("Prime Video",2,"Reacher","https://www.themoviedb.org/find/tt9288030").dated("9288030",20220000).tagged("action crime thriller"),
            new Pick("Prime Video",2,"O Senhor dos Anéis: Os Anéis de Poder","https://www.themoviedb.org/find/tt7631058").dated("7631058",20220000).tagged("fantasy adventure drama"),
            new Pick("Prime Video",2,"Fleabag","https://www.themoviedb.org/find/tt5687612").dated("5687612",20160000).tagged("comedy drama"),
            new Pick("Prime Video",2,"A Maravilhosa Sra. Maisel","https://www.themoviedb.org/find/tt5788792").dated("5788792",20170000).tagged("comedy drama period"),
            new Pick("Prime Video",2,"Upload","https://www.themoviedb.org/find/tt7826376").dated("7826376",20200000).tagged("science_fiction comedy romance"),
            new Pick("Prime Video",2,"Good Omens","https://www.themoviedb.org/find/tt1869454").dated("1869454",20190000).tagged("fantasy comedy"),
            new Pick("Prime Video",1,"Vermelho, Branco e Sangue Azul","https://www.themoviedb.org/find/tt10172266").dated("10172266",20230000).tagged("romance comedy lgbtq"),
            new Pick("Prime Video",1,"Air: A História por Trás do Logo","https://www.themoviedb.org/find/tt16419074").dated("16419074",20230000).tagged("based_on_true_story drama biography"),
            new Pick("Prime Video",1,"Sound of Metal","https://www.themoviedb.org/find/tt5363618").dated("5363618",20190000).tagged("drama music"),
            new Pick("HBO Max",1,"Interestelar","https://www.themoviedb.org/find/tt0816692").sourceOnly().dated("0816692",20140000).tagged("drama adventure science_fiction"),
            new Pick("HBO Max",1,"A Origem","https://www.themoviedb.org/find/tt1375666").sourceOnly().dated("1375666",20100000).tagged("action thriller science_fiction"),
            new Pick("HBO Max",1,"Matrix","https://www.themoviedb.org/find/tt0133093").sourceOnly().dated("0133093",19990000).tagged("action thriller science_fiction"),
            new Pick("HBO Max",1,"Matrix Reloaded","https://www.themoviedb.org/find/tt0234215").sourceOnly().dated("0234215",20030000).tagged("action thriller science_fiction"),
            new Pick("HBO Max",1,"Matrix Revolutions","https://www.themoviedb.org/find/tt0242653").sourceOnly().dated("0242653",20030000).tagged("action thriller science_fiction"),
            new Pick("HBO Max",1,"Duna","https://www.themoviedb.org/find/tt1160419").sourceOnly().dated("1160419",20210000).tagged("action adventure drama science_fiction"),
            new Pick("Sony Pictures",1,"A Chegada","https://www.themoviedb.org/find/tt2543164").sourceOnly().dated("2543164",20160000).tagged("drama adventure science_fiction"),
            new Pick("Sony Pictures",1,"Blade Runner 2049","https://www.themoviedb.org/find/tt1856101").sourceOnly().dated("1856101",20170000).tagged("thriller drama science_fiction"),
            new Pick("HBO Max",1,"Blade Runner: O Caçador de Androides","https://www.themoviedb.org/find/tt0083658").sourceOnly().dated("0083658",19820000).tagged("thriller drama science_fiction"),
            new Pick("Disney+",1,"Perdido em Marte","https://www.themoviedb.org/find/tt3659388").sourceOnly().dated("3659388",20150000).tagged("drama adventure science_fiction"),
            new Pick("HBO Max",1,"Gravidade","https://www.themoviedb.org/find/tt1454468").sourceOnly().dated("1454468",20130000).tagged("drama adventure science_fiction"),
            new Pick("Disney+",1,"Avatar","https://www.themoviedb.org/find/tt0499549").sourceOnly().dated("0499549",20090000).tagged("adventure action science_fiction fantasy"),
            new Pick("Disney+",1,"Avatar: O Caminho da Água","https://www.themoviedb.org/find/tt1630029").sourceOnly().dated("1630029",20220000).tagged("adventure action science_fiction fantasy"),
            new Pick("Disney+",1,"Titanic","https://www.themoviedb.org/find/tt0120338").sourceOnly().dated("0120338",19970000).tagged("drama romance"),
            new Pick("HBO Max",1,"Diário de uma Paixão","https://www.themoviedb.org/find/tt0332280").sourceOnly().dated("0332280",20040000).tagged("drama romance"),
            new Pick("Universal",1,"Orgulho e Preconceito","https://www.themoviedb.org/find/tt0414387").sourceOnly().dated("0414387",20050000).tagged("drama romance"),
            new Pick("Lionsgate",1,"La La Land: Cantando Estações","https://www.themoviedb.org/find/tt3783958").sourceOnly().dated("3783958",20160000).tagged("drama music romance"),
            new Pick("Sony Pictures",1,"Me Chame pelo Seu Nome","https://www.themoviedb.org/find/tt5726616").sourceOnly().dated("5726616",20170000).tagged("drama romance lgbtq"),
            new Pick("A24",1,"Moonlight: Sob a Luz do Luar","https://www.themoviedb.org/find/tt4975722").sourceOnly().dated("4975722",20160000).tagged("drama lgbtq"),
            new Pick("StudioCanal",1,"Carol","https://www.themoviedb.org/find/tt2402927").sourceOnly().dated("2402927",20150000).tagged("drama romance lgbtq"),
            new Pick("Disney+",1,"Com Amor, Simon","https://www.themoviedb.org/find/tt5164432").sourceOnly().dated("5164432",20180000).tagged("comedy romance lgbtq"),
            new Pick("Disney+",1,"O Diabo Veste Prada","https://www.themoviedb.org/find/tt0458352").sourceOnly().dated("0458352",20060000).tagged("drama comedy"),
            new Pick("Paramount+",1,"Meninas Malvadas","https://www.themoviedb.org/find/tt0377092").sourceOnly().dated("0377092",20040000).tagged("comedy"),
            new Pick("Sony Pictures",1,"As Branquelas","https://www.themoviedb.org/find/tt0381707").sourceOnly().dated("0381707",20040000).tagged("comedy"),
            new Pick("Universal",1,"O Diário de Bridget Jones","https://www.themoviedb.org/find/tt0247638").sourceOnly().dated("0247638",20010000).tagged("romance comedy"),
            new Pick("Disney+",1,"10 Coisas que Eu Odeio em Você","https://www.themoviedb.org/find/tt0147800").sourceOnly().dated("0147800",19990000).tagged("comedy romance"),
            new Pick("Universal",1,"Um Lugar Chamado Notting Hill","https://www.themoviedb.org/find/tt0125439").sourceOnly().dated("0125439",19990000).tagged("comedy romance"),
            new Pick("CJ Entertainment",1,"Parasita","https://www.themoviedb.org/find/tt6751668").sourceOnly().dated("6751668",20190000).tagged("drama crime thriller"),
            new Pick("Lionsgate",1,"Entre Facas e Segredos","https://www.themoviedb.org/find/tt8946378").sourceOnly().dated("8946378",20190000).tagged("comedy crime mystery"),
            new Pick("Disney+",1,"Garota Exemplar","https://www.themoviedb.org/find/tt2267998").sourceOnly().dated("2267998",20140000).tagged("drama crime thriller"),
            new Pick("Paramount+",1,"Ilha do Medo","https://www.themoviedb.org/find/tt1130884").sourceOnly().dated("1130884",20100000).tagged("thriller drama mystery"),
            new Pick("Disney+",1,"O Sexto Sentido","https://www.themoviedb.org/find/tt0167404").sourceOnly().dated("0167404",19990000).tagged("thriller drama mystery"),
            new Pick("Universal",1,"Corra!","https://www.themoviedb.org/find/tt5052448").sourceOnly().dated("5052448",20170000).tagged("thriller horror"),
            new Pick("A24",1,"Hereditário","https://www.themoviedb.org/find/tt7784604").sourceOnly().dated("7784604",20180000).tagged("drama horror"),
            new Pick("Paramount+",1,"Um Lugar Silencioso","https://www.themoviedb.org/find/tt6644200").sourceOnly().dated("6644200",20180000).tagged("thriller horror"),
            new Pick("HBO Max",1,"Invocação do Mal","https://www.themoviedb.org/find/tt1457767").sourceOnly().dated("1457767",20130000).tagged("thriller horror"),
            new Pick("Paramount+",1,"Pânico","https://www.themoviedb.org/find/tt0117571").sourceOnly().dated("0117571",19960000).tagged("thriller horror"),
            new Pick("HBO Max",1,"O Iluminado","https://www.themoviedb.org/find/tt0081505").sourceOnly().dated("0081505",19800000).tagged("thriller horror"),
            new Pick("Disney+",1,"Alien: O Oitavo Passageiro","https://www.themoviedb.org/find/tt0078748").sourceOnly().dated("0078748",19790000).tagged("science_fiction thriller horror"),
            new Pick("Universal",1,"Jurassic Park: O Parque dos Dinossauros","https://www.themoviedb.org/find/tt0107290").sourceOnly().dated("0107290",19930000).tagged("science_fiction thriller adventure"),
            new Pick("Universal",1,"De Volta para o Futuro","https://www.themoviedb.org/find/tt0088763").sourceOnly().dated("0088763",19850000).tagged("science_fiction comedy adventure"),
            new Pick("Universal",1,"De Volta para o Futuro 2","https://www.themoviedb.org/find/tt0096874").sourceOnly().dated("0096874",19890000).tagged("science_fiction comedy adventure"),
            new Pick("Universal",1,"De Volta para o Futuro 3","https://www.themoviedb.org/find/tt0099088").sourceOnly().dated("0099088",19900000).tagged("science_fiction comedy adventure"),
            new Pick("HBO Max",1,"O Senhor dos Anéis: A Sociedade do Anel","https://www.themoviedb.org/find/tt0120737").sourceOnly().dated("0120737",20010000).tagged("fantasy adventure"),
            new Pick("HBO Max",1,"O Senhor dos Anéis: As Duas Torres","https://www.themoviedb.org/find/tt0167261").sourceOnly().dated("0167261",20020000).tagged("fantasy adventure"),
            new Pick("HBO Max",1,"O Senhor dos Anéis: O Retorno do Rei","https://www.themoviedb.org/find/tt0167260").sourceOnly().dated("0167260",20030000).tagged("fantasy adventure"),
            new Pick("HBO Max",1,"Harry Potter e a Pedra Filosofal","https://www.themoviedb.org/find/tt0241527").sourceOnly().dated("0241527",20010000).tagged("fantasy adventure"),
            new Pick("HBO Max",1,"Harry Potter e a Câmara Secreta","https://www.themoviedb.org/find/tt0295297").sourceOnly().dated("0295297",20020000).tagged("fantasy adventure"),
            new Pick("HBO Max",1,"Harry Potter e o Prisioneiro de Azkaban","https://www.themoviedb.org/find/tt0304141").sourceOnly().dated("0304141",20040000).tagged("fantasy adventure"),
            new Pick("HBO Max",1,"Harry Potter e o Cálice de Fogo","https://www.themoviedb.org/find/tt0330373").sourceOnly().dated("0330373",20050000).tagged("fantasy adventure"),
            new Pick("HBO Max",1,"Harry Potter e a Ordem da Fênix","https://www.themoviedb.org/find/tt0373889").sourceOnly().dated("0373889",20070000).tagged("fantasy adventure"),
            new Pick("HBO Max",1,"Harry Potter e o Enigma do Príncipe","https://www.themoviedb.org/find/tt0417741").sourceOnly().dated("0417741",20090000).tagged("fantasy adventure"),
            new Pick("HBO Max",1,"Harry Potter e as Relíquias da Morte: Parte 1","https://www.themoviedb.org/find/tt0926084").sourceOnly().dated("0926084",20100000).tagged("fantasy adventure"),
            new Pick("HBO Max",1,"Harry Potter e as Relíquias da Morte: Parte 2","https://www.themoviedb.org/find/tt1201607").sourceOnly().dated("1201607",20110000).tagged("fantasy adventure"),
            new Pick("Disney+",1,"Doutor Estranho","https://www.themoviedb.org/find/tt1211837").sourceOnly().dated("1211837",20160000).tagged("fantasy adventure superhero action"),
            new Pick("Disney+",1,"Doutor Estranho no Multiverso da Loucura","https://www.themoviedb.org/find/tt9419884").sourceOnly().dated("9419884",20220000).tagged("fantasy adventure superhero action"),
            new Pick("Disney+",1,"Vingadores: Guerra Infinita","https://www.themoviedb.org/find/tt4154756").sourceOnly().dated("4154756",20180000).tagged("adventure superhero science_fiction action"),
            new Pick("Disney+",1,"Os Vingadores","https://www.themoviedb.org/find/tt0848228").sourceOnly().dated("0848228",20120000).tagged("adventure superhero science_fiction action"),
            new Pick("Disney+",1,"Homem de Ferro","https://www.themoviedb.org/find/tt0371746").sourceOnly().dated("0371746",20080000).tagged("adventure superhero science_fiction action"),
            new Pick("Sony Pictures",1,"Homem-Aranha: Sem Volta para Casa","https://www.themoviedb.org/find/tt10872600").sourceOnly().dated("10872600",20210000).tagged("adventure superhero science_fiction action"),
            new Pick("Sony Pictures",1,"Homem-Aranha no Aranhaverso","https://www.themoviedb.org/find/tt4633694").sourceOnly().dated("4633694",20180000).tagged("action adventure science_fiction superhero animation"),
            new Pick("Sony Pictures",1,"Homem-Aranha: Através do Aranhaverso","https://www.themoviedb.org/find/tt9362722").sourceOnly().dated("9362722",20230000).tagged("action adventure science_fiction superhero animation"),
            new Pick("Netflix",1,"A Viagem de Chihiro","https://www.themoviedb.org/find/tt0245429").sourceOnly().dated("0245429",20010000).tagged("fantasy adventure animation anime"),
            new Pick("Netflix",1,"Meu Amigo Totoro","https://www.themoviedb.org/find/tt0096283").sourceOnly().dated("0096283",19880000).tagged("fantasy adventure animation anime"),
            new Pick("Netflix",1,"O Castelo Animado","https://www.themoviedb.org/find/tt0347149").sourceOnly().dated("0347149",20040000).tagged("fantasy adventure animation anime"),
            new Pick("Crunchyroll",1,"Your Name","https://www.themoviedb.org/find/tt5311514").sourceOnly().dated("5311514",20160000).tagged("fantasy drama romance animation anime"),
            new Pick("Disney+",1,"Toy Story","https://www.themoviedb.org/find/tt0114709").sourceOnly().dated("0114709",19950000).tagged("adventure comedy family animation"),
            new Pick("Disney+",1,"Procurando Nemo","https://www.themoviedb.org/find/tt0266543").sourceOnly().dated("0266543",20030000).tagged("adventure comedy family animation"),
            new Pick("Disney+",1,"Monstros S.A.","https://www.themoviedb.org/find/tt0198781").sourceOnly().dated("0198781",20010000).tagged("comedy family animation"),
            new Pick("Universal",1,"Shrek","https://www.themoviedb.org/find/tt0126029").sourceOnly().dated("0126029",20010000).tagged("comedy family fantasy adventure animation"),
            new Pick("Netflix",2,"Breaking Bad","https://www.themoviedb.org/find/tt0903747").sourceOnly().dated("0903747",20080000).tagged("crime thriller drama"),
            new Pick("Netflix",2,"Better Call Saul","https://www.themoviedb.org/find/tt3032476").sourceOnly().dated("3032476",20150000).tagged("crime thriller drama"),
            new Pick("Disney+",2,"Lost","https://www.themoviedb.org/find/tt0411008").sourceOnly().dated("0411008",20040000).tagged("adventure mystery"),
            new Pick("HBO Max",2,"Friends","https://www.themoviedb.org/find/tt0108778").sourceOnly().dated("0108778",19940000).tagged("romance comedy"),
            new Pick("Universal",2,"The Office","https://www.themoviedb.org/find/tt0386676").sourceOnly().dated("0386676",20050000).tagged("comedy"),
            new Pick("Disney+",2,"Modern Family","https://www.themoviedb.org/find/tt1442437").sourceOnly().dated("1442437",20090000).tagged("family comedy"),
            new Pick("Netflix",2,"Brooklyn Nine-Nine","https://www.themoviedb.org/find/tt2467372").sourceOnly().dated("2467372",20130000).tagged("crime comedy"),
            new Pick("HBO Max",2,"The Big Bang Theory","https://www.themoviedb.org/find/tt0898266").sourceOnly().dated("0898266",20070000).tagged("comedy"),
            new Pick("Disney+",2,"How I Met Your Mother","https://www.themoviedb.org/find/tt0460649").sourceOnly().dated("0460649",20050000).tagged("romance comedy"),
            new Pick("Disney+",2,"Grey’s Anatomy","https://www.themoviedb.org/find/tt0413573").sourceOnly().dated("0413573",20050000).tagged("romance drama"),
            new Pick("Universal",2,"Dr. House","https://www.themoviedb.org/find/tt0412142").sourceOnly().dated("0412142",20040000).tagged("mystery drama"),
            new Pick("BBC",2,"Sherlock","https://www.themoviedb.org/find/tt1475582").sourceOnly().dated("1475582",20100000).tagged("crime drama thriller mystery"),
            new Pick("Disney+",2,"The Walking Dead","https://www.themoviedb.org/find/tt1520211").sourceOnly().dated("1520211",20100000).tagged("drama horror"),
            new Pick("HBO Max",2,"Supernatural","https://www.themoviedb.org/find/tt0460681").sourceOnly().dated("0460681",20050000).tagged("horror drama fantasy"),
            new Pick("HBO Max",2,"The Vampire Diaries","https://www.themoviedb.org/find/tt1405406").sourceOnly().dated("1405406",20090000).tagged("horror drama romance fantasy"),
            new Pick("History",2,"Vikings","https://www.themoviedb.org/find/tt2306299").sourceOnly().dated("2306299",20130000).tagged("adventure drama period action"),
            new Pick("Netflix",2,"Peaky Blinders","https://www.themoviedb.org/find/tt2442560").sourceOnly().dated("2442560",20130000).tagged("crime thriller drama"),
            new Pick("Netflix",2,"La Casa de Papel","https://www.themoviedb.org/find/tt6468322").sourceOnly().dated("6468322",20170000).tagged("drama crime thriller"),
            new Pick("Netflix",2,"Você","https://www.themoviedb.org/find/tt7335184").sourceOnly().dated("7335184",20180000).tagged("drama crime thriller"),
            new Pick("Apple TV",2,"Ruptura","https://www.themoviedb.org/find/tt11280740").sourceOnly().dated("11280740",20220000).tagged("drama mystery thriller science_fiction"),
            new Pick("Apple TV",2,"Ted Lasso","https://www.themoviedb.org/find/tt10986410").sourceOnly().dated("10986410",20200000).tagged("comedy drama"),
            new Pick("Apple TV",2,"Silo","https://www.themoviedb.org/find/tt14688458").sourceOnly().dated("14688458",20230000).tagged("drama mystery thriller science_fiction"),
            new Pick("Disney+",2,"O Urso","https://www.themoviedb.org/find/tt14452776").sourceOnly().dated("14452776",20220000).tagged("comedy drama"),
            new Pick("Crunchyroll",2,"Attack on Titan","https://www.themoviedb.org/find/tt2560140").sourceOnly().dated("2560140",20130000).tagged("action adventure fantasy drama anime animation"),
            new Pick("Crunchyroll",2,"Demon Slayer: Kimetsu no Yaiba","https://www.themoviedb.org/find/tt9335498").sourceOnly().dated("9335498",20190000).tagged("action adventure fantasy drama anime animation")
        };
    }
    static ArrayList<Pick> recommendations(Map<String,String> providers,int page,List<Pick> live,int day){
        LinkedHashMap<String,List<Pick>> groups=new LinkedHashMap<>();
        Set<String> seen=new HashSet<>();
        ArrayList<Pick> pool=new ArrayList<>(live);
        List<Pick> fixed=Arrays.asList(catalog());
        Collections.rotate(fixed,day);Collections.sort(fixed,(l,r)->Integer.compare(r.fresh,l.fresh));
        pool.addAll(fixed);
        for(Pick p:pool){
            if(page!=0&&p.kind!=page)continue;
            if(p.pkg==null)p.pkg=providers.get(p.service);
            if(p.pkg==null||!seen.add(p.pkg+":"+p.title.toLowerCase(Locale.ROOT)))continue;
            if(!groups.containsKey(p.pkg))groups.put(p.pkg,new ArrayList<>());
            groups.get(p.pkg).add(p);
        }
        ArrayList<Pick> result=new ArrayList<>();
        for(int i=0;i<32;i++){
            int prev=result.size();
            for(List<Pick> group:groups.values())if(i<group.size()&&result.size()<32)result.add(group.get(i));
            if(result.size()==prev)break;
        }
        return result;
    }
    void saveLiveCatalog(List<Pick> items){
        try{JSONArray a=new JSONArray();for(Pick p:items)a.put(new JSONObject().put("service",p.service).put("kind",p.kind).put("title",p.title).put("url",p.url).put("art",p.art).put("pkg",p.pkg).put("fresh",p.fresh).put("vertical",p.vertical).put("imdb",p.imdb).put("summary",p.summary).put("genres",p.genres));prefs.edit().putString("liveCatalog28",a.toString()).apply();}catch(Exception ignored){}
    }
    List<Pick> readLiveCatalog(Set<String> installed){
        ArrayList<Pick> result=new ArrayList<>();try{JSONArray a=new JSONArray(prefs.getString("liveCatalog28","[]"));for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);String pkg=o.optString("pkg");if(!installed.contains(pkg))continue;Pick p=new Pick(o.getString("service"),o.getInt("kind"),o.getString("title"),o.getString("url"),o.optString("art"));p.pkg=pkg;p.fresh=o.optInt("fresh");p.vertical=o.optString("vertical",null);p.imdb=o.optString("imdb",null);p.summary=o.optString("summary",null);p.genres=o.optString("genres",null);result.add(p);}}catch(Exception ignored){}return result;
    }
    List<Pick> channels(Map<String,ResolveInfo> apps,PackageManager pm){
        ArrayList<Pick> live=new ArrayList<>();
        if(Build.VERSION.SDK_INT<26)return live;
        try(Cursor c=getContentResolver().query(Uri.parse("content://android.media.tv/preview_program"),
            new String[]{"package_name","type","title","intent_uri","poster_art_uri","searchable","release_date","thumbnail_uri","short_description","long_description","canonical_genre"},null,null,null)){
            if(c==null)return live;
            Map<String,Integer> counts=new HashMap<>();
            while(c.moveToNext()&&live.size()<1000){
                String pkg=c.getString(0),title=c.getString(2),url=c.getString(3);
                if(!apps.containsKey(pkg)||title==null||url==null||c.getInt(5)!=1||c.isNull(1))continue;
                int type=c.getInt(1);
                int kind=type==android.media.tv.TvContract.PreviewPrograms.TYPE_MOVIE?1:
                    type==android.media.tv.TvContract.PreviewPrograms.TYPE_TV_SERIES?2:0;
                if(kind==0||!url.startsWith("https://"))continue;
                int count=counts.containsKey(pkg)?counts.get(pkg):0;
                if(count>=12)continue;
                String name=service(pkg);
                if(name.isEmpty()&&apps.get(pkg).loadLabel(pm).toString().toLowerCase(Locale.ROOT).contains("televizo"))name="IPTV";
                if(name.isEmpty())name=apps.get(pkg).loadLabel(pm).toString();
                String art=c.getString(7);if(art==null)art=c.getString(4);
                Pick p=new Pick(name,kind,title,url,art==null?"":art);p.pkg=pkg;p.vertical=c.getString(4);
                p.genres=c.getString(10);p.summary=c.getString(9);if(p.summary==null)p.summary=c.getString(8);
                for(Pick original:catalog())if(original.url.equals(p.url)){p.imdb=original.imdb;p.fresh=original.fresh;break;}
                String dt=c.getString(6);
                
                if(dt!=null&&dt.matches("[12][0-9]{3}(-[0-9]{2}){0,2}.*")){
                    String digits=dt.replaceAll("[^0-9]","")+"0000";
                    p.fresh=Integer.parseInt(digits.substring(0,8));
                }
                live.add(p);counts.put(pkg,count+1);
            }
        }catch(Exception ignored){}
        return live;
    }
    ArrayList<Pick> picks=new ArrayList<>();
    final android.util.LruCache<String,Bitmap> artCache=new android.util.LruCache<String,Bitmap>(6144){
        protected int sizeOf(String k,Bitmap b){return Math.max(1,b.getByteCount()/1024);}
    };
    final Set<String> fetching=new HashSet<>();
    int shownPage;
    void revealCard(int index){
        if(shownPage==0||index<4){goTop();return;}
        int y=window.getScrollY(),top=px(GRID_Y-TOP)+px(24)+index/4*px(115);
        int dest=Math.max(top+px(115)-window.getHeight(),Math.min(y,top));
        if(scroll!=null)scroll.cancel();
        scroll=ObjectAnimator.ofInt(window,"scrollY",y,dest);
        scroll.setDuration(180);scroll.setInterpolator(new DecelerateInterpolator());scroll.start();
    }
    static String[] credits(Pick p){
        if(p.service.equals("IPTV")&&p.imdb==null){
            String alias=iptvTitle(p.title);
            Pick fixed=LocalCredits.byName.get(p.kind+"|"+alias);
            if(fixed!=null&&sameTitle(fixed,p))return credits(fixed);
            return suppliedCredits(p);
        }
        switch(p.title){
            case "Peaky Blinders: O Homem Imortal":return new String[]{"Durante a Segunda Guerra, Tommy Shelby deixa o isolamento e volta a Birmingham para enfrentar ameaças que envolvem sua família e o futuro do país.","Cillian Murphy, Barry Keoghan, Rebecca Ferguson","Tom Harper"};
            case "Supergirl":return new String[]{"Kara Zor-El parte em uma jornada pelo espaço ao lado de uma jovem que busca justiça. A viagem a obriga a confrontar as perdas de seu passado.","Milly Alcock, Eve Ridley, Matthias Schoenaerts","Craig Gillespie"};
            case "Enola Holmes 3":return new String[]{"Uma investigação em Malta desvia Enola de seus planos pessoais. Entre pistas e velhos conhecidos, ela precisa decidir em quem confiar.","Millie Bobby Brown, Henry Cavill, Louis Partridge","Philip Barantini"};
            case "Zootopia 2":return new String[]{"Judy e Nick seguem o rastro de uma serpente que abalou a cidade. O caso leva os dois a bairros desconhecidos e põe a parceria à prova.","Ginnifer Goodwin, Jason Bateman, Ke Huy Quan","Jared Bush e Byron Howard"};
            case "O Cavaleiro dos Sete Reinos":return new String[]{"Dunk quer provar que merece o título de cavaleiro. Com o jovem Egg como escudeiro, ele entra em um torneio que o coloca no caminho dos Targaryen.","Peter Claffey, Dexter Sol Ansell, Daniel Ings","Owen Harris e Sarah Adina Smith"};
            case "Quem Ama Cuida":return new String[]{"Acusada de um crime, Adriana precisa reconstruir a própria vida e encontrar uma forma de provar sua inocência.","Leticia Colin, Chay Suede, Tony Ramos","Amora Mautner"};
            case "Jovem Sherlock":return new String[]{"Um assassinato em Oxford envolve o jovem Sherlock Holmes em uma investigação que revela uma conspiração além dos muros da universidade.","Hero Fiennes Tiffin, Dónal Finn, Zine Tseng","Guy Ritchie"};
            case "Madison":return new String[]{"Após uma perda, uma família de Nova York encontra no vale do rio Madison, em Montana, um lugar para lidar com o luto e reconstruir seus vínculos.","Michelle Pfeiffer, Kurt Russell, Beau Garrett","Christina Alexandra Voros"};
            case "Moana":return new String[]{"Quando sua ilha começa a perder a vida, Moana atravessa o oceano em busca do semideus Maui e da pedra que pode restaurar o equilíbrio do mar.","Auliʻi Cravalho, Dwayne Johnson, Rachel House","Ron Clements e John Musker"};
            case "Encanto":return new String[]{"Mirabel cresceu em uma família em que todos receberam dons mágicos, menos ela. Ao notar rachaduras na casa, decide descobrir o que ameaça a magia dos Madrigal.","Stephanie Beatriz, María Cecilia Botero, John Leguizamo","Jared Bush e Byron Howard"};
            case "Loki":return new String[]{"Uma fuga com o Tesseract coloca Loki sob a custódia de uma agência que vigia o tempo. Para escapar, ele terá de investigar outra versão de si mesmo.","Tom Hiddleston, Owen Wilson, Sophia Di Martino","Kate Herron, Justin Benson e Aaron Moorhead"};
            case "The Mandalorian":return new String[]{"Um caçador de recompensas aceita uma missão nos confins da galáxia. Quando descobre quem deve entregar, acaba se tornando o protetor de seu alvo.","Pedro Pascal, Carl Weathers, Giancarlo Esposito","Dave Filoni, Rick Famuyiwa e Deborah Chow"};
            case "Duna: Parte Dois":return new String[]{"Paul Atreides se alia a Chani e aos Fremen contra os responsáveis pela queda de sua família. Suas visões anunciam o preço de uma possível vitória.","Timothée Chalamet, Zendaya, Rebecca Ferguson","Denis Villeneuve","0NW4P371MNSJ4Q6JS5KVBIDW8Q"};
            case "Barbie":return new String[]{"Algo estranho acontece na rotina perfeita de Barbie. Em busca de respostas, ela parte para o mundo real com Ken e descobre o que significa fazer as próprias escolhas.","Margot Robbie, Ryan Gosling, America Ferrera","Greta Gerwig","0GKNEEOK90DYICABAGL9ZQTBTO"};
            case "The Last of Us":return new String[]{"Em um mundo devastado por uma infecção, Joel aceita levar Ellie para fora de uma zona de quarentena. A jornada transforma a relação entre os dois.","Pedro Pascal, Bella Ramsey, Gabriel Luna","Craig Mazin, Neil Druckmann e Peter Hoar","0SXU9XGQHIAILEAI7XOAM83LHH"};
            case "A Casa do Dragão":return new String[]{"A escolha de um sucessor para o Trono de Ferro divide os Targaryen. Antigos aliados se tornam rivais em uma disputa que ameaça levar dragões à guerra.","Emma D’Arcy, Olivia Cooke, Matt Smith","Miguel Sapochnik, Clare Kilner e Geeta Vasant Patel","0NHPJTH4TZNNHV84XPADZKCODD"};
            case "O Auto da Compadecida":return new String[]{"No sertão da Paraíba, João Grilo e Chicó inventam planos para sobreviver. Uma visita inesperada coloca os dois diante de um julgamento bem diferente.","Matheus Nachtergaele, Selton Mello, Fernanda Montenegro","Guel Arraes"};
            case "Minha Mãe É uma Peça":return new String[]{"Ao ouvir o que os filhos pensam dela, Dona Hermínia decide sair de casa e visitar uma tia. Enquanto os filhos sentem sua falta, ela relembra a vida em família.","Paulo Gustavo, Mariana Xavier, Rodrigo Pandolfo","André Pellenz"};
            case "Os Outros":return new String[]{"Uma briga entre adolescentes de um condomínio carioca vira uma disputa entre os pais. Cada tentativa de resolver o conflito produz consequências mais graves.","Adriana Esteves, Milhem Cortaz, Maeve Jinkings","Luisa Lima"};
            case "Top Gun: Maverick":return new String[]{"Maverick volta à escola de aviação para preparar pilotos para uma missão arriscada. Entre os alunos está o filho de seu antigo companheiro de voo.","Tom Cruise, Miles Teller, Jennifer Connelly","Joseph Kosinski","0N5Z41O1A09NOGBMJDHZGADXGW"};
            case "Sonic 2":return new String[]{"Robotnik retorna com Knuckles em busca de uma esmeralda poderosa. Sonic e seu novo amigo Tails precisam encontrá-la antes dos rivais.","Ben Schwartz, Idris Elba, Jim Carrey","Jeff Fowler","0MRWHFUXKQ7EB6CLKN8Q3E8WES"};
            case "Tulsa King":return new String[]{"Depois de 25 anos preso, Dwight espera ser recebido como herói pela máfia de Nova York. Em vez disso, recebe a missão de começar uma operação em Oklahoma.","Sylvester Stallone, Andrea Savage, Martin Starr","Allen Coulter e Ben Richardson","0IYF42GTKZ63WN73T0UYHQ73CY"};
            case "Dexter":return new String[]{"De dia, Dexter analisa vestígios de sangue para a polícia de Miami. Longe do laboratório, ele segue um código secreto para escolher suas vítimas.","Michael C. Hall, Jennifer Carpenter, David Zayas","Michael Cuesta e Marcos Siega","0RE3W0FRR60MRW67A66WCH51D2"};
            case "Uma Ideia de Você":return new String[]{"Ao acompanhar a filha a um festival, Solène conhece o vocalista de uma banda famosa. O romance precisa sobreviver à exposição pública.","Anne Hathaway, Nicholas Galitzine, Ella Rubin","Michael Showalter"};
            case "A Guerra do Amanhã":return new String[]{"Soldados do futuro chegam ao presente em busca de reforços. Um professor é convocado para combater uma invasão que ameaça a sobrevivência de sua filha.","Chris Pratt, Yvonne Strahovski, J. K. Simmons","Chris McKay"};
            case "Fallout":return new String[]{"Lucy deixa a segurança de um abrigo subterrâneo e descobre uma superfície onde facções disputam tecnologia e poder entre as ruínas de Los Angeles.","Ella Purnell, Aaron Moten, Walton Goggins","Jonathan Nolan e outros"};
            case "The Boys":return new String[]{"Depois de uma tragédia envolvendo um super-herói, Hughie se junta a um grupo determinado a expor o que a indústria dos heróis esconde.","Karl Urban, Jack Quaid, Antony Starr","Dan Trachtenberg e outros"};
            case "Stranger Things":return new String[]{"O desaparecimento de um garoto leva seus amigos a uma menina com poderes e a um laboratório que esconde uma passagem para outra dimensão.","Millie Bobby Brown, Finn Wolfhard, Winona Ryder","Matt e Ross Duffer, Shawn Levy"};
            case "Enola Holmes":return new String[]{"Quando a mãe desaparece, Enola foge dos irmãos e segue as pistas deixadas por ela. No caminho, cruza com um jovem aristocrata em perigo.","Millie Bobby Brown, Henry Cavill, Sam Claflin","Harry Bradbeer"};
            case "Wandinha":return new String[]{"Na Escola Nunca Mais, Wandinha tenta dominar suas visões enquanto investiga uma sequência de ataques e um mistério ligado aos próprios pais.","Jenna Ortega, Emma Myers, Catherine Zeta-Jones","Tim Burton, Gandja Monteiro e James Marshall"};
            case "O Projeto Adam":return new String[]{"Um piloto que viaja no tempo cai em 2022 e encontra a si mesmo aos 12 anos. Juntos, tentam mudar o destino de sua família.","Ryan Reynolds, Walker Scobell, Zoe Saldaña","Shawn Levy"};
            case "Dark":return new String[]{"O sumiço de duas crianças em uma cidade alemã revela conexões entre quatro famílias e acontecimentos separados por décadas.","Louis Hofmann, Lisa Vicari, Maja Schöne","Baran bo Odar"};
            case "Klaus":return new String[]{"Enviado a uma ilha onde todos vivem em conflito, um carteiro conhece um fabricante de brinquedos. Uma entrega inesperada muda a rotina da comunidade.","Jason Schwartzman, J. K. Simmons, Rashida Jones","Sergio Pablos"};
            case "ONE PIECE":return new String[]{"Luffy procura o tesouro que pode torná-lo rei dos piratas. Antes de enfrentar os perigos do mar, precisa reunir uma tripulação disposta a segui-lo.","Iñaki Godoy, Emily Rudd, Mackenyu","Marc Jobst, Emma Sullivan e outros"};
            case "A Família Mitchell e a Revolta das Máquinas":return new String[]{"Uma viagem para levar Katie à faculdade é interrompida por uma rebelião de robôs. A família Mitchell acaba se tornando a última esperança da humanidade.","Abbi Jacobson, Danny McBride, Maya Rudolph","Michael Rianda e Jeff Rowe"};
            case "Roma":return new String[]{"Cleo acompanha a ruptura de uma família na Cidade do México enquanto enfrenta uma gravidez inesperada.","Yalitza Aparicio, Marina de Tavira","Alfonso Cuarón"};
            case "O Irlandês":return new String[]{"Um caminhoneiro se torna executor da máfia e confidente do líder sindical Jimmy Hoffa.","Robert De Niro, Al Pacino","Martin Scorsese"};
            case "História de um Casamento":return new String[]{"Uma atriz e um diretor de teatro tentam criar o filho em duas cidades após a separação.","Scarlett Johansson, Adam Driver","Noah Baumbach"};
            case "Não Olhe para Cima":return new String[]{"Dois astrônomos tentam convencer o mundo de que um cometa ameaça a Terra.","Leonardo DiCaprio, Jennifer Lawrence","Adam McKay"};
            case "Bird Box":return new String[]{"Uma mulher conduz duas crianças de olhos vendados por um rio tomado por ameaças invisíveis.","Sandra Bullock, Trevante Rhodes","Susanne Bier"};
            case "Resgate":return new String[]{"Um mercenário precisa tirar o filho de um traficante de uma cidade sitiada.","Chris Hemsworth, Rudhraksh Jaiswal","Sam Hargrave"};
            case "Resgate 2":return new String[]{"Tyler Rake invade uma prisão na Geórgia para salvar uma família.","Chris Hemsworth, Golshifteh Farahani","Sam Hargrave"};
            case "O Poço":return new String[]{"Em uma prisão vertical, uma plataforma de comida deixa os últimos andares à mercê dos primeiros.","Iván Massagué, Antonia San Juan","Galder Gaztelu-Urrutia"};
            case "A Sociedade da Neve":return new String[]{"Sobreviventes de um acidente aéreo nos Andes enfrentam frio e fome à espera de resgate.","Enzo Vogrincic, Matías Recalt","J. A. Bayona"};
            case "Pinóquio de Guillermo del Toro":return new String[]{"Na Itália fascista, um artesão enlutado dá forma a um menino de madeira.","Ewan McGregor, David Bradley","Guillermo del Toro e Mark Gustafson"};
            case "Nimona":return new String[]{"Uma jovem capaz de mudar de forma ajuda um cavaleiro acusado de assassinato.","Chloë Grace Moretz, Riz Ahmed","Nick Bruno e Troy Quane"};
            case "A Fera do Mar":return new String[]{"Uma clandestina embarca com um caçador de monstros e questiona as histórias que ouviu sobre eles.","Karl Urban, Zaris-Angel Hator","Chris Williams"};
            case "Tick, Tick... Boom!":return new String[]{"Às vésperas dos 30 anos, um compositor tenta colocar seu primeiro musical em cartaz.","Andrew Garfield, Alexandra Shipp","Lin-Manuel Miranda"};
            case "Ataque dos Cães":return new String[]{"A chegada de uma viúva e seu filho altera a rotina de dois irmãos fazendeiros.","Benedict Cumberbatch, Kirsten Dunst","Jane Campion"};
            case "Nada de Novo no Front":return new String[]{"Um jovem alemão descobre a realidade das trincheiras na Primeira Guerra Mundial.","Felix Kammerer, Albrecht Schuch","Edward Berger"};
            case "Glass Onion: Um Mistério Knives Out":return new String[]{"Benoit Blanc investiga uma morte durante uma reunião de amigos em uma ilha grega.","Daniel Craig, Edward Norton","Rian Johnson"};
            case "The Crown":return new String[]{"Elizabeth II assume o trono britânico e precisa conciliar a família com as crises de Estado.","Claire Foy, Olivia Colman","Stephen Daldry"};
            case "Bridgerton":return new String[]{"Uma colunista anônima expõe os romances e segredos da alta sociedade londrina.","Nicola Coughlan, Phoebe Dynevor","Julie Anne Robinson"};
            case "O Gambito da Rainha":return new String[]{"Uma órfã prodígio do xadrez disputa torneios internacionais enquanto luta contra a dependência.","Anya Taylor-Joy, Marielle Heller","Scott Frank"};
            case "Round 6":return new String[]{"Pessoas endividadas disputam uma fortuna em versões mortais de brincadeiras infantis.","Lee Jung-jae, Wi Ha-joon","Hwang Dong-hyuk"};
            case "Heartstopper":return new String[]{"A amizade entre Charlie e Nick se transforma em romance nos corredores da escola.","Joe Locke, Kit Connor","Euros Lyn"};
            case "Sex Education":return new String[]{"Otis e Maeve organizam uma clínica clandestina de aconselhamento sexual na escola.","Asa Butterfield, Emma Mackey","Ben Taylor"};
            case "Arcane":return new String[]{"Duas irmãs acabam em lados opostos do conflito entre Piltover e Zaun.","Hailee Steinfeld, Ella Purnell","Pascal Charrue e Arnaud Delord"};
            case "Black Mirror":return new String[]{"Histórias independentes exploram o preço de viver cercado por tecnologias cada vez mais íntimas.","Bryce Dallas Howard, Daniel Kaluuya","Joe Wright, Otto Bathurst"};
            case "The Witcher":return new String[]{"Um caçador de monstros cruza o caminho de uma feiticeira e de uma princesa fugitiva.","Henry Cavill, Anya Chalotra","Alik Sakharov"};
            case "Mindhunter":return new String[]{"Agentes do FBI entrevistam assassinos presos para entender padrões de comportamento.","Jonathan Groff, Holt McCallany","David Fincher"};
            case "Narcos":return new String[]{"Agentes antidrogas perseguem os chefes dos cartéis colombianos.","Wagner Moura, Pedro Pascal","José Padilha"};
            case "Ozark":return new String[]{"Um consultor financeiro leva a família para o Missouri para lavar dinheiro de um cartel.","Jason Bateman, Laura Linney","Jason Bateman"};
            case "Alice in Borderland":return new String[]{"Em uma Tóquio deserta, jogadores precisam vencer desafios para continuar vivos.","Kento Yamazaki, Tao Tsuchiya","Shinsuke Sato"};
            case "Sandman":return new String[]{"Após décadas de cativeiro, Sonho procura os objetos que sustentam seu reino.","Tom Sturridge, Vivienne Acheampong","Mike Barker"};
            case "Cyberpunk: Mercenários":return new String[]{"Um estudante de Night City se junta a mercenários que modificam o próprio corpo.","Kenn, Aoi Yuki","Hiroyuki Imaishi"};
            case "Castlevania":return new String[]{"Um caçador de vampiros enfrenta o exército de Drácula ao lado de uma maga e um aliado improvável.","Richard Armitage, Alejandra Reynoso","Sam Deats"};
            case "Frozen":return new String[]{"Anna parte em busca da irmã Elsa depois que o reino fica preso em um inverno sem fim.","Kristen Bell, Idina Menzel","Chris Buck e Jennifer Lee"};
            case "Frozen 2":return new String[]{"Uma voz misteriosa leva Elsa a uma floresta ligada ao passado de sua família.","Idina Menzel, Kristen Bell","Chris Buck e Jennifer Lee"};
            case "Divertida Mente":return new String[]{"As emoções de Riley tentam ajudá-la a lidar com a mudança para uma nova cidade.","Amy Poehler, Phyllis Smith","Pete Docter"};
            case "Divertida Mente 2":return new String[]{"A chegada da Ansiedade muda o comando da mente de Riley em um acampamento de hóquei.","Amy Poehler, Maya Hawke","Kelsey Mann"};
            case "Viva: A Vida é uma Festa":return new String[]{"Miguel atravessa o mundo dos mortos para descobrir por que sua família proibiu a música.","Anthony Gonzalez, Gael García Bernal","Lee Unkrich"};
            case "Soul":return new String[]{"Um pianista de jazz tenta voltar ao próprio corpo a tempo de realizar um sonho.","Jamie Foxx, Tina Fey","Pete Docter"};
            case "Luca":return new String[]{"Dois monstros marinhos disfarçados de meninos passam o verão em uma vila italiana.","Jacob Tremblay, Jack Dylan Grazer","Enrico Casarosa"};
            case "Red: Crescer é uma Fera":return new String[]{"Uma adolescente se transforma em panda vermelho sempre que as emoções tomam conta.","Rosalie Chiang, Sandra Oh","Domee Shi"};
            case "WALL-E":return new String[]{"Um robô que recolhe lixo na Terra segue uma visitante até uma nave cheia de humanos.","Ben Burtt, Elissa Knight","Andrew Stanton"};
            case "Ratatouille":return new String[]{"Um rato apaixonado por gastronomia encontra um parceiro na cozinha de um restaurante parisiense.","Patton Oswalt, Lou Romano","Brad Bird"};
            case "Vingadores: Ultimato":return new String[]{"Os Vingadores sobreviventes procuram uma maneira de reverter o que Thanos fez.","Robert Downey Jr., Chris Evans","Anthony e Joe Russo"};
            case "Pantera Negra":return new String[]{"T’Challa volta a Wakanda para assumir o trono e enfrenta um rival que conhece os segredos do reino.","Chadwick Boseman, Michael B. Jordan","Ryan Coogler"};
            case "Guardiões da Galáxia":return new String[]{"Um grupo de foragidos precisa impedir que uma esfera poderosa caia nas mãos de Ronan.","Chris Pratt, Zoe Saldaña","James Gunn"};
            case "WandaVision":return new String[]{"Wanda e Visão vivem em uma cidade onde cada década parece um programa de televisão diferente.","Elizabeth Olsen, Paul Bettany","Matt Shakman"};
            case "Andor":return new String[]{"Cassian Andor se envolve na resistência contra o Império enquanto procura respostas sobre a família.","Diego Luna, Stellan Skarsgård","Toby Haynes"};
            case "Ahsoka":return new String[]{"Ahsoka procura um grande almirante desaparecido que ameaça a Nova República.","Rosario Dawson, Natasha Liu Bordizzo","Dave Filoni"};
            case "Cavaleiro da Lua":return new String[]{"Um funcionário de museu descobre que divide o corpo com um mercenário ligado a um deus egípcio.","Oscar Isaac, Ethan Hawke","Mohamed Diab"};
            case "Gavião Arqueiro":return new String[]{"Clint Barton tenta voltar para casa no Natal enquanto uma jovem arqueira atrai antigos inimigos.","Jeremy Renner, Hailee Steinfeld","Rhys Thomas"};
            case "Succession":return new String[]{"Os filhos de um magnata da mídia disputam o controle do império familiar.","Brian Cox, Jeremy Strong","Mark Mylod"};
            case "Game of Thrones":return new String[]{"Famílias rivais disputam o Trono de Ferro enquanto uma ameaça avança do norte.","Emilia Clarke, Kit Harington","Alan Taylor"};
            case "Chernobyl":return new String[]{"Cientistas e trabalhadores tentam conter as consequências de uma explosão nuclear na Ucrânia.","Jared Harris, Stellan Skarsgård","Johan Renck"};
            case "Euphoria":return new String[]{"Rue volta da reabilitação e tenta encontrar seu lugar entre os colegas de escola.","Zendaya, Hunter Schafer","Sam Levinson"};
            case "The White Lotus":return new String[]{"O convívio entre hóspedes e funcionários de resorts de luxo expõe disputas de poder.","Jennifer Coolidge, Murray Bartlett","Mike White"};
            case "True Detective":return new String[]{"Investigações criminais transformam a vida dos detetives que as conduzem.","Matthew McConaughey, Woody Harrelson","Cary Joji Fukunaga"};
            case "Os Sopranos":return new String[]{"Tony Soprano começa a fazer terapia enquanto administra a família e a máfia de Nova Jersey.","James Gandolfini, Edie Falco","David Chase"};
            case "A Sete Palmos":return new String[]{"Após a morte do pai, os irmãos Fisher herdam uma funerária em Los Angeles.","Peter Krause, Michael C. Hall","Alan Ball"};
            case "Barry":return new String[]{"Um matador de aluguel descobre o teatro e tenta abandonar a vida criminosa.","Bill Hader, Sarah Goldberg","Bill Hader"};
            case "Pacificador":return new String[]{"Um vigilante recebe uma missão secreta que coloca suas convicções à prova.","John Cena, Danielle Brooks","James Gunn"};
            case "Invencível":return new String[]{"Ao herdar poderes do pai, Mark descobre o que existe por trás da reputação do maior herói da Terra.","Steven Yeun, J. K. Simmons","Robert Valley"};
            case "Reacher":return new String[]{"Um ex-policial militar acusado de homicídio investiga uma conspiração em uma pequena cidade.","Alan Ritchson, Willa Fitzgerald","Thomas Vincent"};
            case "O Senhor dos Anéis: Os Anéis de Poder":return new String[]{"Na Segunda Era da Terra-média, Galadriel procura sinais do retorno de Sauron.","Morfydd Clark, Robert Aramayo","J. A. Bayona"};
            case "Fleabag":return new String[]{"Uma londrina usa o humor para lidar com o luto, os romances e um café à beira da falência.","Phoebe Waller-Bridge, Sian Clifford","Harry Bradbeer"};
            case "A Maravilhosa Sra. Maisel":return new String[]{"Uma dona de casa de Nova York descobre seu talento para a comédia após a separação.","Rachel Brosnahan, Alex Borstein","Amy Sherman-Palladino"};
            case "Upload":return new String[]{"Depois de morrer, Nathan acorda em uma vida digital administrada por uma empresa.","Robbie Amell, Andy Allo","Greg Daniels"};
            case "Good Omens":return new String[]{"Um anjo e um demônio unem forças para impedir o apocalipse.","Michael Sheen, David Tennant","Douglas Mackinnon"};
            case "Vermelho, Branco e Sangue Azul":return new String[]{"O filho da presidente americana e um príncipe britânico precisam fingir amizade após um escândalo.","Taylor Zakhar Perez, Nicholas Galitzine","Matthew López"};
            case "Air: A História por Trás do Logo":return new String[]{"Um executivo da Nike aposta o futuro da divisão de basquete em Michael Jordan.","Matt Damon, Viola Davis","Ben Affleck"};
            case "Sound of Metal":return new String[]{"Um baterista perde a audição e precisa repensar a vida que construiu na estrada.","Riz Ahmed, Olivia Cooke","Darius Marder"};
            case "Interestelar":return new String[]{"Um piloto deixa os filhos na Terra para procurar um planeta habitável além de um buraco de minhoca.","Matthew McConaughey, Anne Hathaway","Christopher Nolan"};
            case "A Origem":return new String[]{"Um especialista em invadir sonhos recebe a missão de plantar uma ideia na mente de um herdeiro.","Leonardo DiCaprio, Joseph Gordon-Levitt","Christopher Nolan"};
            case "Matrix":return new String[]{"Um programador descobre que o mundo em que vive é uma simulação.","Keanu Reeves, Carrie-Anne Moss","Lana e Lilly Wachowski"};
            case "Matrix Reloaded":return new String[]{"Neo procura o Arquiteto enquanto as máquinas avançam sobre Zion.","Keanu Reeves, Laurence Fishburne","Lana e Lilly Wachowski"};
            case "Matrix Revolutions":return new String[]{"Com Zion sob ataque, Neo busca uma trégua com as máquinas.","Keanu Reeves, Carrie-Anne Moss","Lana e Lilly Wachowski"};
            case "Duna":return new String[]{"Paul Atreides chega ao planeta desértico de Arrakis, centro de uma disputa pela especiaria.","Timothée Chalamet, Rebecca Ferguson","Denis Villeneuve"};
            case "A Chegada":return new String[]{"Uma linguista é convocada para decifrar a linguagem de visitantes extraterrestres.","Amy Adams, Jeremy Renner","Denis Villeneuve"};
            case "Blade Runner 2049":return new String[]{"Uma descoberta leva o policial K a procurar um antigo caçador de replicantes.","Ryan Gosling, Harrison Ford","Denis Villeneuve"};
            case "Blade Runner: O Caçador de Androides":return new String[]{"Deckard persegue replicantes fugitivos que procuram seu criador em Los Angeles.","Harrison Ford, Rutger Hauer","Ridley Scott"};
            case "Perdido em Marte":return new String[]{"Abandonado em Marte, um astronauta precisa produzir comida e contatar a Terra.","Matt Damon, Jessica Chastain","Ridley Scott"};
            case "Gravidade":return new String[]{"Destroços destroem uma nave e deixam dois astronautas à deriva em órbita.","Sandra Bullock, George Clooney","Alfonso Cuarón"};
            case "Avatar":return new String[]{"Um ex-fuzileiro passa a viver entre os Na’vi e questiona sua missão em Pandora.","Sam Worthington, Zoe Saldaña","James Cameron"};
            case "Avatar: O Caminho da Água":return new String[]{"A família Sully procura abrigo entre os recifes de Pandora quando os humanos retornam.","Sam Worthington, Zoe Saldaña","James Cameron"};
            case "Titanic":return new String[]{"Dois passageiros de classes diferentes se apaixonam na viagem inaugural do Titanic.","Kate Winslet, Leonardo DiCaprio","James Cameron"};
            case "Diário de uma Paixão":return new String[]{"Um homem lê para uma idosa a história de dois jovens separados pelas convenções sociais.","Ryan Gosling, Rachel McAdams","Nick Cassavetes"};
            case "Orgulho e Preconceito":return new String[]{"Elizabeth Bennet precisa rever suas primeiras impressões sobre o reservado senhor Darcy.","Keira Knightley, Matthew Macfadyen","Joe Wright"};
            case "La La Land: Cantando Estações":return new String[]{"Uma atriz e um pianista tentam conciliar o romance com a vida artística em Los Angeles.","Emma Stone, Ryan Gosling","Damien Chazelle"};
            case "Me Chame pelo Seu Nome":return new String[]{"Durante um verão na Itália, Elio se apaixona por um pesquisador hospedado pela família.","Timothée Chalamet, Armie Hammer","Luca Guadagnino"};
            case "Moonlight: Sob a Luz do Luar":return new String[]{"Em três fases da vida, Chiron busca afeto e constrói sua identidade em Miami.","Trevante Rhodes, Mahershala Ali","Barry Jenkins"};
            case "Carol":return new String[]{"Uma fotógrafa e uma mulher em processo de divórcio se apaixonam na Nova York dos anos 1950.","Cate Blanchett, Rooney Mara","Todd Haynes"};
            case "Com Amor, Simon":return new String[]{"Simon troca mensagens com um colega anônimo e tenta proteger sua privacidade na escola.","Nick Robinson, Katherine Langford","Greg Berlanti"};
            case "O Diabo Veste Prada":return new String[]{"Uma aspirante a jornalista vira assistente de uma exigente editora de moda.","Anne Hathaway, Meryl Streep","David Frankel"};
            case "Meninas Malvadas":return new String[]{"Cady entra no grupo mais popular da escola e se envolve em uma disputa por influência.","Lindsay Lohan, Rachel McAdams","Mark Waters"};
            case "As Branquelas":return new String[]{"Dois agentes do FBI se disfarçam de herdeiras para investigar uma ameaça de sequestro.","Shawn Wayans, Marlon Wayans","Keenen Ivory Wayans"};
            case "O Diário de Bridget Jones":return new String[]{"Bridget registra em um diário suas resoluções de ano-novo e dois interesses amorosos.","Renée Zellweger, Colin Firth","Sharon Maguire"};
            case "10 Coisas que Eu Odeio em Você":return new String[]{"Para poder sair com Bianca, um estudante tenta encontrar um par para a irmã dela.","Julia Stiles, Heath Ledger","Gil Junger"};
            case "Um Lugar Chamado Notting Hill":return new String[]{"Um livreiro londrino recebe a visita de uma estrela de Hollywood em sua loja.","Hugh Grant, Julia Roberts","Roger Michell"};
            case "Parasita":return new String[]{"Uma família consegue empregos na casa de um casal rico escondendo os laços entre seus integrantes.","Song Kang-ho, Choi Woo-shik","Bong Joon Ho"};
            case "Entre Facas e Segredos":return new String[]{"Benoit Blanc interroga os herdeiros de um escritor encontrado morto após o aniversário.","Daniel Craig, Ana de Armas","Rian Johnson"};
            case "Garota Exemplar":return new String[]{"O desaparecimento de Amy transforma o marido no principal suspeito diante das câmeras.","Ben Affleck, Rosamund Pike","David Fincher"};
            case "Ilha do Medo":return new String[]{"Dois agentes investigam o sumiço de uma paciente de um hospital isolado em uma ilha.","Leonardo DiCaprio, Mark Ruffalo","Martin Scorsese"};
            case "O Sexto Sentido":return new String[]{"Um psicólogo tenta ajudar um menino que diz enxergar pessoas mortas.","Bruce Willis, Haley Joel Osment","M. Night Shyamalan"};
            case "Corra!":return new String[]{"Chris conhece a família da namorada e estranha o comportamento dos convidados.","Daniel Kaluuya, Allison Williams","Jordan Peele"};
            case "Hereditário":return new String[]{"Após a morte da avó, uma família descobre uma herança assustadora.","Toni Collette, Alex Wolff","Ari Aster"};
            case "Um Lugar Silencioso":return new String[]{"Uma família vive em silêncio para escapar de criaturas que caçam pelo som.","Emily Blunt, John Krasinski","John Krasinski"};
            case "Invocação do Mal":return new String[]{"Ed e Lorraine Warren investigam fenômenos na casa de uma família em Rhode Island.","Vera Farmiga, Patrick Wilson","James Wan"};
            case "Pânico":return new String[]{"Um assassino mascarado persegue Sidney e seus colegas com perguntas sobre filmes de terror.","Neve Campbell, Courteney Cox","Wes Craven"};
            case "O Iluminado":return new String[]{"Um escritor aceita cuidar de um hotel isolado com a família durante o inverno.","Jack Nicholson, Shelley Duvall","Stanley Kubrick"};
            case "Alien: O Oitavo Passageiro":return new String[]{"A tripulação de uma nave comercial atende a um sinal e leva uma criatura a bordo.","Sigourney Weaver, Tom Skerritt","Ridley Scott"};
            case "Jurassic Park: O Parque dos Dinossauros":return new String[]{"Uma falha de segurança solta dinossauros em um parque ainda em fase de testes.","Sam Neill, Laura Dern","Steven Spielberg"};
            case "De Volta para o Futuro":return new String[]{"Marty viaja até 1955 e interfere no primeiro encontro dos próprios pais.","Michael J. Fox, Christopher Lloyd","Robert Zemeckis"};
            case "De Volta para o Futuro 2":return new String[]{"Uma viagem ao futuro altera o presente e obriga Marty a retornar a 1955.","Michael J. Fox, Christopher Lloyd","Robert Zemeckis"};
            case "De Volta para o Futuro 3":return new String[]{"Marty procura o doutor Brown no Velho Oeste e precisa encontrar um caminho de volta.","Michael J. Fox, Christopher Lloyd","Robert Zemeckis"};
            case "O Senhor dos Anéis: A Sociedade do Anel":return new String[]{"Frodo deixa o Condado com um anel que precisa destruir nas terras de Mordor.","Elijah Wood, Ian McKellen","Peter Jackson"};
            case "O Senhor dos Anéis: As Duas Torres":return new String[]{"Frodo e Sam aceitam a ajuda de Gollum enquanto Rohan se prepara para o cerco.","Elijah Wood, Viggo Mortensen","Peter Jackson"};
            case "O Senhor dos Anéis: O Retorno do Rei":return new String[]{"Aragorn reúne aliados para defender Gondor enquanto Frodo se aproxima da Montanha da Perdição.","Viggo Mortensen, Elijah Wood","Peter Jackson"};
            case "Harry Potter e a Pedra Filosofal":return new String[]{"Harry descobre que é bruxo e começa a estudar em Hogwarts.","Daniel Radcliffe, Emma Watson","Chris Columbus"};
            case "Harry Potter e a Câmara Secreta":return new String[]{"Ataques misteriosos levam Harry a investigar uma câmara escondida em Hogwarts.","Daniel Radcliffe, Rupert Grint","Chris Columbus"};
            case "Harry Potter e o Prisioneiro de Azkaban":return new String[]{"A fuga de Sirius Black traz revelações sobre a família de Harry.","Daniel Radcliffe, Gary Oldman","Alfonso Cuarón"};
            case "Harry Potter e o Cálice de Fogo":return new String[]{"O nome de Harry aparece entre os competidores de um perigoso torneio de magia.","Daniel Radcliffe, Emma Watson","Mike Newell"};
            case "Harry Potter e a Ordem da Fênix":return new String[]{"Harry organiza um grupo secreto para ensinar defesa contra as artes das trevas.","Daniel Radcliffe, Imelda Staunton","David Yates"};
            case "Harry Potter e o Enigma do Príncipe":return new String[]{"Dumbledore mostra a Harry lembranças que podem revelar a fraqueza de Voldemort.","Daniel Radcliffe, Michael Gambon","David Yates"};
            case "Harry Potter e as Relíquias da Morte: Parte 1":return new String[]{"Harry, Rony e Hermione deixam Hogwarts para procurar as Horcruxes.","Daniel Radcliffe, Emma Watson","David Yates"};
            case "Harry Potter e as Relíquias da Morte: Parte 2":return new String[]{"A busca pelas últimas Horcruxes leva o trio de volta a Hogwarts para a batalha final.","Daniel Radcliffe, Ralph Fiennes","David Yates"};
            case "Doutor Estranho":return new String[]{"Um cirurgião perde a precisão das mãos e encontra uma escola de artes místicas no Nepal.","Benedict Cumberbatch, Tilda Swinton","Scott Derrickson"};
            case "Doutor Estranho no Multiverso da Loucura":return new String[]{"Strange protege uma jovem capaz de atravessar universos enquanto enfrenta uma antiga aliada.","Benedict Cumberbatch, Elizabeth Olsen","Sam Raimi"};
            case "Vingadores: Guerra Infinita":return new String[]{"Heróis espalhados pelo universo tentam impedir Thanos de reunir as Joias do Infinito.","Robert Downey Jr., Josh Brolin","Anthony e Joe Russo"};
            case "Os Vingadores":return new String[]{"Nick Fury reúne uma equipe de heróis para deter uma invasão liderada por Loki.","Robert Downey Jr., Chris Evans","Joss Whedon"};
            case "Homem de Ferro":return new String[]{"Tony Stark constrói uma armadura para escapar do cativeiro e revê os negócios da família.","Robert Downey Jr., Gwyneth Paltrow","Jon Favreau"};
            case "Homem-Aranha: Sem Volta para Casa":return new String[]{"Peter pede ajuda ao Doutor Estranho para apagar a revelação de sua identidade.","Tom Holland, Zendaya","Jon Watts"};
            case "Homem-Aranha no Aranhaverso":return new String[]{"Miles Morales aprende a ser herói com a ajuda de visitantes de outras dimensões.","Shameik Moore, Jake Johnson","Bob Persichetti, Peter Ramsey e Rodney Rothman"};
            case "Homem-Aranha: Através do Aranhaverso":return new String[]{"Miles reencontra Gwen e descobre uma sociedade de heróis que protege o multiverso.","Shameik Moore, Hailee Steinfeld","Joaquim Dos Santos, Kemp Powers e Justin K. Thompson"};
            case "A Viagem de Chihiro":return new String[]{"Chihiro começa a trabalhar em uma casa de banhos para espíritos para salvar os pais.","Rumi Hiiragi, Miyu Irino","Hayao Miyazaki"};
            case "Meu Amigo Totoro":return new String[]{"Duas irmãs encontram criaturas da floresta perto da nova casa no campo.","Noriko Hidaka, Chika Sakamoto","Hayao Miyazaki"};
            case "O Castelo Animado":return new String[]{"Uma maldição transforma Sophie em idosa e a leva ao castelo ambulante de um mago.","Chieko Baisho, Takuya Kimura","Hayao Miyazaki"};
            case "Your Name":return new String[]{"Dois adolescentes que vivem longe um do outro começam a trocar de corpo durante o sono.","Ryunosuke Kamiki, Mone Kamishiraishi","Makoto Shinkai"};
            case "Toy Story":return new String[]{"O brinquedo favorito de Andy perde espaço para um patrulheiro espacial recém-chegado.","Tom Hanks, Tim Allen","John Lasseter"};
            case "Procurando Nemo":return new String[]{"Um peixe-palhaço atravessa o oceano com Dory para encontrar o filho capturado.","Albert Brooks, Ellen DeGeneres","Andrew Stanton"};
            case "Monstros S.A.":return new String[]{"Dois monstros precisam devolver uma criança que atravessou uma porta proibida.","John Goodman, Billy Crystal","Pete Docter"};
            case "Shrek":return new String[]{"Um ogro aceita resgatar uma princesa para recuperar a tranquilidade de seu pântano.","Mike Myers, Eddie Murphy","Andrew Adamson e Vicky Jenson"};
            case "Breaking Bad":return new String[]{"Um professor de química diagnosticado com câncer entra no tráfico com um ex-aluno.","Bryan Cranston, Aaron Paul","Vince Gilligan"};
            case "Better Call Saul":return new String[]{"Jimmy McGill tenta afirmar-se como advogado antes de adotar o nome Saul Goodman.","Bob Odenkirk, Rhea Seehorn","Vince Gilligan"};
            case "Lost":return new String[]{"Sobreviventes de um desastre aéreo descobrem que a ilha onde caíram esconde outros habitantes.","Matthew Fox, Evangeline Lilly","J. J. Abrams"};
            case "Friends":return new String[]{"Seis amigos dividem apartamentos, amores e mudanças de carreira em Nova York.","Jennifer Aniston, Courteney Cox","James Burrows"};
            case "The Office":return new String[]{"Uma equipe de documentário acompanha o cotidiano de uma filial de uma empresa de papel.","Steve Carell, Rainn Wilson","Ken Kwapis"};
            case "Modern Family":return new String[]{"Três núcleos de uma mesma família tentam conciliar rotinas e gerações diferentes.","Ed O’Neill, Sofía Vergara","Jason Winer"};
            case "Brooklyn Nine-Nine":return new String[]{"Um detetive brincalhão precisa se adaptar ao novo capitão de uma delegacia do Brooklyn.","Andy Samberg, Andre Braugher","Phil Lord e Christopher Miller"};
            case "The Big Bang Theory":return new String[]{"Dois físicos têm a rotina alterada pela chegada de uma vizinha aspirante a atriz.","Jim Parsons, Kaley Cuoco","James Burrows"};
            case "How I Met Your Mother":return new String[]{"Ted conta aos filhos como seus amigos e encontros em Nova York o levaram até a mãe deles.","Josh Radnor, Cobie Smulders","Pamela Fryman"};
            case "Grey’s Anatomy":return new String[]{"Meredith Grey começa a residência em cirurgia e enfrenta decisões difíceis dentro e fora do hospital.","Ellen Pompeo, Sandra Oh","Peter Horton"};
            case "Dr. House":return new String[]{"Um médico brilhante e difícil de conviver lidera uma equipe dedicada a casos incomuns.","Hugh Laurie, Lisa Edelstein","Bryan Singer"};
            case "Sherlock":return new String[]{"Sherlock Holmes divide apartamento e investigações com o médico John Watson na Londres moderna.","Benedict Cumberbatch, Martin Freeman","Paul McGuigan"};
            case "The Walking Dead":return new String[]{"Um policial acorda do coma em meio a uma epidemia e procura a família.","Andrew Lincoln, Norman Reedus","Frank Darabont"};
            case "Supernatural":return new String[]{"Dois irmãos percorrem os Estados Unidos investigando fenômenos sobrenaturais.","Jared Padalecki, Jensen Ackles","David Nutter"};
            case "The Vampire Diaries":return new String[]{"Elena se aproxima de dois irmãos vampiros ligados ao passado de sua cidade.","Nina Dobrev, Paul Wesley","Marcos Siega"};
            case "Vikings":return new String[]{"Ragnar desafia seu líder ao planejar uma expedição para o oeste.","Travis Fimmel, Katheryn Winnick","Johan Renck"};
            case "Peaky Blinders":return new String[]{"Tommy Shelby tenta expandir os negócios da família em Birmingham após a Primeira Guerra.","Cillian Murphy, Paul Anderson","Otto Bathurst"};
            case "La Casa de Papel":return new String[]{"Um estrategista reúne especialistas para ocupar a Casa da Moeda da Espanha.","Álvaro Morte, Úrsula Corberó","Jesús Colmenar"};
            case "Você":return new String[]{"Um livreiro transforma o interesse por uma cliente em uma obsessão perigosa.","Penn Badgley, Elizabeth Lail","Lee Toland Krieger"};
            case "Ruptura":return new String[]{"Funcionários de uma empresa passam por um procedimento que separa as memórias profissionais das pessoais.","Adam Scott, Britt Lower","Ben Stiller"};
            case "Ted Lasso":return new String[]{"Um técnico de futebol americano é contratado para comandar um clube de futebol inglês.","Jason Sudeikis, Hannah Waddingham","Tom Marshall"};
            case "Silo":return new String[]{"Uma engenheira investiga as regras que mantêm uma comunidade em um abrigo subterrâneo.","Rebecca Ferguson, Common","Morten Tyldum"};
            case "O Urso":return new String[]{"Um chef volta a Chicago para administrar a lanchonete deixada pelo irmão.","Jeremy Allen White, Ayo Edebiri","Christopher Storer"};
            case "Attack on Titan":return new String[]{"Após um ataque à cidade, Eren decide combater os gigantes que cercam a humanidade.","Yuki Kaji, Yui Ishikawa","Tetsuro Araki"};
            case "Demon Slayer: Kimetsu no Yaiba":return new String[]{"Tanjiro procura uma cura para a irmã depois que um demônio ataca sua família.","Natsuki Hanae, Akari Kito","Haruo Sotozaki"};
        }
        return suppliedCredits(p);
    }
    static final class LocalCredits {
        static final Map<String,Pick> byName=new HashMap<>();
        static {for(Pick fixed:catalog())byName.put(fixed.kind+"|"+iptvTitle(fixed.title),fixed);}
    }
    static String[] suppliedCredits(Pick p){
        return new String[]{p.summary==null||p.summary.trim().isEmpty()?"Sinopse indisponível.":p.summary,p.castNames==null||p.castNames.isEmpty()?"Não informado":p.castNames,p.directorName==null||p.directorName.isEmpty()?"Não informada":p.directorName};
    }


    FrameLayout detail,infoPanel;
    TextView heroTarget;
    ImageView scene;
    View origin;
    Pick current;
    final List<View> choices=new ArrayList<>();
    Map<String,String> installed=new HashMap<>();
    android.animation.ValueAnimator transition;
    boolean leaving;
    float progress;
    Rect sourceRect;
    int choice;
    static String iptvTitle(String title){
        if(title==null||title.equalsIgnoreCase("null"))return "";
        String t=plain(title);
        t=t.replaceAll("^(?:(?:br|pt|filmes|series|netflix|hbo max|prime video|disney plus|apple tv|paramount plus) +)+", "");
        t=t.replaceAll("\\b(?:4k|uhd|fhd|hd|sd|1080p|720p|2160p|dub|dublado|dublada|legendado|legendada|dual audio|dual|multi audio|hdr|hevc)\\b", " ");
        t=t.replaceAll(" +", " ").trim();
        t=t.replaceAll("\\s+\\b(?:19|20)\\d{2}\\b$", "").trim();
        t=t.replaceAll("\\bii\\b", "2").replaceAll("\\biii\\b", "3").replaceAll("\\bparte (\\d+)\\b", "$1");
        switch(t){case "interstellar":return "interestelar";case "dune part two":case "dune 2":case "duna parte dois":case "duna parte 2":return "duna 2";case "wednesday":return "wandinha";case "house of the dragon":return "a casa do dragao";default:return t;}
    }
    static int matchYear(Pick p){
        if(p.fresh>=19000000)return p.fresh/10000;
        java.util.regex.Matcher m=java.util.regex.Pattern.compile("[\\[(]((?:19|20)\\d{2})[\\])]").matcher(p.title);
        return m.find()?Integer.parseInt(m.group(1)):0;
    }
    static boolean sameTitle(Pick a,Pick b){
        if(a.kind!=b.kind)return false;
        if(a.imdb!=null&&b.imdb!=null&&!a.imdb.isEmpty()&&!b.imdb.isEmpty())return a.imdb.equals(b.imdb);
        if(a.tmdb!=null&&b.tmdb!=null&&a.tmdb.matches("[1-9][0-9]*")&&b.tmdb.matches("[1-9][0-9]*"))return a.tmdb.equals(b.tmdb);
        if(a.url.equals(b.url))return true;
        if(a.service.equals("IPTV")||b.service.equals("IPTV")){
            int ay=matchYear(a),by=matchYear(b);if(ay!=0&&by!=0&&ay!=by)return false;
            for(String x:new String[]{a.title,a.originalTitle})for(String y:new String[]{b.title,b.originalTitle}){
                String k=iptvTitle(x);if(!k.isEmpty()&&k.equals(iptvTitle(y)))return true;
            }
            return false;
        }
        if(!a.titleKey().equals(b.titleKey()))return false;
        return a.fresh==0||b.fresh==0||a.fresh/10000==b.fresh/10000||a.service.equals(b.service);
    }
    static class ServerIndex {
        final Map<String,List<Pick>> keys=new HashMap<>();
        void add(String key,Pick p){
            if(key.isEmpty())return;
            String k=p.kind+"|"+key;
            List<Pick> list=keys.get(k);
            if(list==null){list=new ArrayList<>();keys.put(k,list);}
            list.add(p);
        }
        static String[] aliases(Pick p){
            return new String[]{p.url.startsWith("vibe-iptv://")?p.url:"",
                p.tmdb!=null&&p.tmdb.matches("[1-9][0-9]*")?"id:"+p.tmdb:"",
                iptvTitle(p.title),iptvTitle(p.originalTitle)};
        }
        ServerIndex(List<Pick> cache){
            for(Pick p:cache)if(p.service.equals("IPTV")&&p.url.startsWith("vibe-iptv://")&&p.pkg!=null)
                for(String key:aliases(p))add(key,p);
        }
        Pick match(Pick p){
            for(String key:aliases(p)){
                if(key.isEmpty())continue;
                List<Pick> list=keys.get(p.kind+"|"+key);
                if(list==null)continue;
                for(Pick candidate:list)if(sameTitle(p,candidate))return candidate;
            }
            return null;
        }
    }
    volatile List<Pick> serverSnapshot=Collections.emptyList();
    volatile int serverJob;
    long serverStamp=-1;
    long pendingServerStamp=-1; String pendingServerPackage; int pendingServerJob=-1;
    String serverPackage;
    List<Pick> matchedBase;
    void refreshServerIndex(List<Pick> base){
        if(!prefs.contains("iptv39credentials"))return;
        long stamp=prefs.getLong("iptv39time",0);
        String pkg=installed.get("IPTV");
        if(serverStamp==stamp&&Objects.equals(serverPackage,pkg)&&!serverSnapshot.isEmpty()){
            if(matchedBase!=discovered){matchedBase=discovered;indexServer(serverSnapshot,base);}
            return;
        }
        if(pendingServerJob==serverJob&&pendingServerStamp==stamp&&Objects.equals(pendingServerPackage,pkg))return;
        int job=++serverJob,gen=iptvGeneration;
        pendingServerJob=job;pendingServerStamp=stamp;pendingServerPackage=pkg;
        Map<String,String> providers=new LinkedHashMap<>(installed);
        iptvWorker.execute(()->{
            if(job!=serverJob||gen!=iptvGeneration)return;
            List<Pick> cache=iptvCache(providers.get("IPTV"), partial->{
                if(job!=serverJob||gen!=iptvGeneration)return;
                if(partial.size()>200 && partial.size()%1000!=0)return;
                publishIptvBatch(partial,gen);
            });
            if(!cache.isEmpty())LocalCredits.byName.size();
            ArrayList<Pick> combined=new ArrayList<>();
            for(Pick item:base)if(!item.service.equals("IPTV"))combined.add(item);
            combined.addAll(cache);
            ArrayList<Pick> merged=buildIndex(providers,combined);
            runOnUiThread(()->{
                if(isDestroyed()||gen!=iptvGeneration||job!=serverJob)return;
                pendingServerJob=-1;serverSnapshot=cache;searchIndex=merged;serverStamp=stamp;serverPackage=pkg;matchedBase=discovered;
                indexServer(cache,merged);
                savedGrid[1]=savedGrid[2]=null;
                if(refreshSearch!=null)refreshSearch.run();
                if(mode!=0&&detail==null&&extraPage==null)showCached();
            });
        });
    }
    Map<String,Pick> confirmedIptv=Collections.emptyMap();
    int matchTicket;
    Runnable updateIptvButton,updateProviders;
    List<Pick> providerIndex=Collections.emptyList();
    void indexServer(List<Pick> cache,List<Pick> titles){
        int ticket=++matchTicket,gen=iptvGeneration;
        if(!hasIptvCatalog()||cache.isEmpty()){
            confirmedIptv=Collections.emptyMap();return;
        }
        ArrayList<Pick> snapshot=new ArrayList<>(titles);
        iptvWorker.execute(()->{
            ServerIndex server=new ServerIndex(cache);
            Map<String,Pick> matches=new HashMap<>();
            for(Pick p:snapshot){
                if(gen!=iptvGeneration||Thread.currentThread().isInterrupted())return;
                Pick option=server.match(p);
                if(option!=null)matches.put(p.kind+"|"+p.url,option);
            }
            runOnUiThread(()->{
                if(isDestroyed()||gen!=iptvGeneration||ticket!=matchTicket||!hasIptvCatalog())return;
                confirmedIptv=matches;refreshAvailabilityMarks();
                if(updateIptvButton!=null)updateIptvButton.run();
            });
        });
    }
    Pick confirmedOption(Pick p){
        if(!hasIptvCatalog())return null;
        if(p.service.equals("IPTV")&&p.url.startsWith("vibe-iptv://"))return p;
        return confirmedIptv.get(p.kind+"|"+p.url);
    }
    static ArrayList<Pick> streams(Pick p,List<Pick> index,Map<String,String> installed,String[] data){
        LinkedHashMap<String,Pick> out=new LinkedHashMap<>();
        if(!p.unconfirmed&&!p.sourceOnly&&p.pkg!=null&&!p.service.equals("IPTV"))out.put(p.service,p);
        for(Pick other:index)if(!other.service.equals("IPTV")&&!other.unconfirmed&&!other.sourceOnly&&other.pkg!=null&&!out.containsKey(other.service)&&sameTitle(p,other))out.put(other.service,other);
        return new ArrayList<>(out.values());
    }
    TextView detailText(String value,int size,int color,int x,int y,int width,int height,int lines){
        TextView t=label(size,value);t.setTextColor(color);
        if(lines>1){t.setSingleLine(false);t.setMaxLines(lines);t.setLineSpacing(px(2),1);}
        t.setShadowLayer(px(3),0,px(1),0xaa000000);
        add(infoPanel,t,px(x),px(y),px(width),px(height));
        return t;
    }
    String validAge(String value){String n=value.trim().toUpperCase(Locale.ROOT).replace("A","");return n.matches("L|10|12|14|16|18")?n:"";}
    void applyAgeBadge(TextView badge,String value){
        String n=validAge(value);badge.setVisibility(n.isEmpty()?View.GONE:View.VISIBLE);if(n.isEmpty())return;
        int color=n.equals("18")?0xff101010:n.equals("16")?0xffc52032:n.equals("14")?0xffff9028:n.equals("12")?0xffffd332:n.equals("10")?0xff1368a6:0xff007f44;
        badge.setText(n);badge.setTextColor(n.equals("12")||n.equals("14")?Color.BLACK:Color.WHITE);badge.setBackground(box(color,5,false));badge.setContentDescription("Classificação indicativa brasileira "+n);
    }
    String resolveMetadataId(Pick p,String token)throws Exception{
        String type=p.kind==1?"movie":"tv",id=p.tmdb;
        if(id!=null&&id.matches("[1-9][0-9]*"))return id;
        if(p.imdb!=null&&p.imdb.matches("tt[0-9]+")){
            JSONArray found=discoveryJson("find/"+p.imdb+"?external_source=imdb_id",token).optJSONArray(type+"_results");
            if(found!=null&&found.length()>0)return found.getJSONObject(0).optString("id");
        }
        JSONArray found=discoveryJson("search/"+type+"?language=pt-BR&query="+URLEncoder.encode(p.title,"UTF-8"),token).optJSONArray("results");
        if(found!=null)for(int i=0;i<found.length();i++){
            JSONObject c=found.getJSONObject(i);String date=c.optString(p.kind==1?"release_date":"first_air_date");
            if(matchYear(p)!=0&&date.length()>=4&&!date.startsWith(String.valueOf(matchYear(p))))continue;
            if(plain(c.optString(p.kind==1?"title":"name")).equals(p.titleKey())||plain(c.optString(p.kind==1?"original_title":"original_name")).equals(p.titleKey()))return c.optString("id");
        }return null;
    }
    void openDetails(Pick p,View from){
        if(p==null||detail!=null)return;
        root.removeCallbacks(rotate);
        if(scroll!=null)scroll.cancel();
        origin=from!=null?from:getCurrentFocus();
        current=p;choice=0;progress=0;leaving=false;
        sourceRect=new Rect(0,0,w,h);
        if(from!=null&&from!=heroTarget){
            Rect r=new Rect();int[] loc=new int[2];root.getLocationOnScreen(loc);
            if(from.getGlobalVisibleRect(r)){r.offset(-loc[0],-loc[1]);sourceRect=r;}
        }
        String[] data=credits(p);
        if(p.imdb==null&&!p.service.equals("IPTV"))for(Pick known:catalog()){
            if(known.url.equals(p.url)||(p.kind==known.kind&&known.service.equals(p.service)&&
                plain(known.title).equals(plain(p.title))&&p.fresh/10000==known.fresh/10000)){
                data=credits(known);p.imdb=known.imdb;break;
            }
        }
        ArrayList<Pick> options=detailStreams(p);
        detail=new FrameLayout(this);detail.setBackgroundColor(0xff090c13);
        detail.setClickable(true);detail.setPivotX(0);detail.setPivotY(0);
        add(root,detail,0,0,w,h);
        bar.setVisibility(View.INVISIBLE);weather.setVisibility(View.INVISIBLE);
        agenda.setVisibility(View.INVISIBLE);clock.setVisibility(View.INVISIBLE);date.setVisibility(View.INVISIBLE);
        searchButton.bringToFront();profile.bringToFront();
        scene=new ImageView(this);scene.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap photo=large.get(p.url);
        if(photo==null)photo=artCache.get(p.url);
        scene.setImageBitmap(photo);prepareGlass(photo,true);
        scene.setBackground(new GradientDrawable(GradientDrawable.Orientation.BL_TR,new int[]{0xff080d17,0xff254661}));
        add(detail,scene,0,0,w,h);
        View left=new View(this);left.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            new int[]{0xfa050910,0xe6060b12,0x99070b12,0x11080b10,0x00000000}));
        add(detail,left,0,0,w,h);
        View bottom=new View(this);bottom.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0x2203060c,0x0003060c,0x8103060c,0xff05080d}));
        add(detail,bottom,0,0,w,h);
        infoPanel=new FrameLayout(this);add(detail,infoPanel,0,0,w,h);
        int muted=0xffb8c6da,white=Color.WHITE;
        String year=p.imdb!=null&&p.fresh>0?"     •     "+p.fresh/10000:"";
        TextView type=detailText((p.kind==1?"FILME":"SÉRIE")+year,12,0xffa7dfff,48,36,450,23,1);
        type.setLetterSpacing(.13f);
        TextView badge=detailText("",13,white,212,35,36,25,1);
        badge.setGravity(Gravity.CENTER);badge.setTypeface(Typeface.DEFAULT_BOLD);
        String ageKey="age61."+p.kind+"."+p.url;
        applyAgeBadge(badge,prefs.getString(ageKey,ageBR(p)));
        ageWorker.execute(()->{
            try{
                String token=discoveryToken();if(token.isEmpty())return;
                String id=resolveMetadataId(p,token);if(id==null)return;
                JSONArray regions=discoveryJson((p.kind==1?"movie/":"tv/")+id+(p.kind==1?"/release_dates":"/content_ratings"),token).optJSONArray("results");
                String age="";
                if(regions!=null)for(int i=0;i<regions.length();i++){
                    JSONObject region=regions.getJSONObject(i);if(!"BR".equals(region.optString("iso_3166_1")))continue;
                    if(p.kind==2)age=validAge(region.optString("rating"));
                    else {JSONArray releases=region.optJSONArray("release_dates");if(releases!=null)for(int j=0;j<releases.length();j++){String candidate=validAge(releases.getJSONObject(j).optString("certification"));if(!candidate.isEmpty()){age=candidate;break;}}}
                    break;
                }
                final String confirmed=age;if(!confirmed.isEmpty()){prefs.edit().putString(ageKey,confirmed).apply();runOnUiThread(()->{if(current==p&&badge.isAttachedToWindow())applyAgeBadge(badge,confirmed);});}
            }catch(Exception ignored){}
        });
        detailTitleChosen=false;
        primeLogo(p,true);
        TextView synopsis=detailText(data[0],16,0xfff1f4fb,48,171,490,91,4);
        synopsis.setGravity(Gravity.TOP);
        detailText("Elenco",13,muted,48,268,88,25,1);
        detailText(data[1],14,white,138,268,500,25,1);
        detailText(p.kind==1?"Direção":"Direção¹",13,muted,48,297,88,25,1);
        detailText(data[2],14,white,138,297,520,25,1);
        detailText("Gêneros",13,muted,48,326,88,25,1);
        detailText(genreLabel(p),14,white,138,326,560,25,1);
        detailText("Onde assistir",18,white,48,351,410,33,1).setTypeface(Typeface.DEFAULT_BOLD);
        
        HorizontalScrollView rail=new HorizontalScrollView(this);
        rail.setHorizontalScrollBarEnabled(false);rail.setFocusable(false);
        LinearLayout line=new LinearLayout(this);line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);line.setPadding(px(12),0,px(12),0);line.setClipToPadding(false);line.setClipChildren(false);rail.setClipToPadding(false);rail.setHorizontalFadingEdgeEnabled(false);
        rail.addView(line,new FrameLayout.LayoutParams(-2,-1));
        add(infoPanel,rail,px(36),px(386),w-px(72),px(72));
        TextView notice=detailText(options.isEmpty()?"Nenhum serviço identificado para este título.":"",12,muted,48,461,865,25,1);
        if(p.kind==2)detailText("¹ A direção pode variar entre episódios.",11,muted,48,491,700,21,1);
        for(Pick option:options)addProvider(option,line,rail,notice);
        final ArrayList<FrameLayout> serverButtons=new ArrayList<>();
        updateIptvButton=()->{
            if(current!=p||detail==null)return;
            for(FrameLayout oldBtn:serverButtons){
                boolean focused=oldBtn.hasFocus();
                choices.remove(oldBtn);line.removeView(oldBtn);
                if(focused&&!choices.isEmpty())choices.get(0).requestFocus();
            }
            serverButtons.clear();
            if(hasIptvCatalog()){
                Pick matched=confirmedOption(p);
                if(matched!=null){
                    String prefPkg=preferredIptvPkg();
                    String pkg=!prefPkg.isEmpty()?prefPkg:matched.pkg;
                    Pick display=new Pick(iptvAppName(pkg),matched.kind,matched.title,matched.url,matched.art);
                    display.pkg=pkg;
                    FrameLayout btn=addProvider(display,line,rail,notice);
                    btn.setTag(matched.url);serverButtons.add(btn);
                    int at=options.size();
                    if(line.indexOfChild(btn)!=at){
                        line.removeView(btn);line.addView(btn,at);
                        choices.remove(btn);choices.add(at,btn);
                    }
                    notice.setText("Título encontrado no catálogo sincronizado do IPTV ("+iptvAppName(pkg)+").");
                }else if(options.isEmpty())notice.setText("Nenhum serviço confirmado para este título.");
            }else if(!preferredIptvPkg().isEmpty()||!iptvApps.isEmpty()){
                int at=options.size();
                int added=0;
                String chosenPkg=preferredIptvPkg();
                String savedExplicit=prefs.getString("iptv.player","");
                ArrayList<String> showPkgs=new ArrayList<>();
                if(!chosenPkg.isEmpty())showPkgs.add(chosenPkg);
                if(savedExplicit.isEmpty()){
                    for(String k:iptvApps.keySet()){
                        if(showPkgs.size()>=3)break;
                        if(!showPkgs.contains(k))showPkgs.add(k);
                    }
                }
                for(String pkg:showPkgs){
                    String appName=iptvAppName(pkg);
                    Pick sug=new Pick(appName,p.kind,p.title,"vibe-iptv-suggest://"+pkg,p.art);
                    sug.pkg=pkg;
                    FrameLayout btn=addProvider(sug,line,rail,notice);
                    btn.setTag(sug.url);serverButtons.add(btn);
                    int pos=at+added;
                    if(line.indexOfChild(btn)!=pos){
                        line.removeView(btn);line.addView(btn,pos);
                        choices.remove(btn);choices.add(pos,btn);
                    }
                    added++;
                }
                if(options.isEmpty())notice.setText("Sugestão: app de IPTV padrão na TV (conecte uma lista para confirmar).");
            }else if(options.isEmpty())notice.setText("Nenhum serviço confirmado para este título.");
            int focusedIndex=choices.indexOf(getCurrentFocus());if(focusedIndex>=0)choice=focusedIndex;
        };
        updateProviders=()->{
            if(current!=p||detail==null)return;
            for(Pick item:detailStreams(p)){
                boolean known=false;
                for(Pick prev:options)if(prev.service.equals(item.service)){known=true;break;}
                if(known)continue;
                int at=options.size();options.add(item);
                FrameLayout btn=addProvider(item,line,rail,notice);
                line.removeView(btn);line.addView(btn,at);choices.remove(btn);choices.add(at,btn);
                notice.setText("Confira a disponibilidade no aplicativo.");
            }
            int selectedButton=choices.indexOf(getCurrentFocus());if(selectedButton>=0)choice=selectedButton;
        };
        updateIptvButton.run();
        resolveHomeProviders(p);
        addListButton(p,line,notice);addWatchedButton(p,line,notice);
        choices.get(0).requestFocus();
        if(choice<0)choice=0;
        fetchHero(p);
        renderTransition(0);animateDetails();
    }
    FrameLayout addProvider(Pick option,LinearLayout line,HorizontalScrollView rail,TextView notice){
        final int white=Color.WHITE;
            FrameLayout btn=new FrameLayout(this);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(px(202),px(53));
            lp.rightMargin=px(14);line.addView(btn,lp);
            ImageView logo=new ImageView(this);
            Bitmap providerLogo=providerMarks.get(option.service);
            if(providerLogo!=null)logo.setImageBitmap(providerLogo);
            else if(option.service.equals("IPTV"))logo.setImageDrawable(iptvMark(25));
            if(option.pkg!=null&&providerLogo==null){
                Drawable.ConstantState cachedIcon=serviceIcons.get(option.pkg);
                if(cachedIcon!=null)logo.setImageDrawable(cachedIcon.newDrawable(getResources()));
                else artPool.execute(()->{try{
                    Drawable icon=getPackageManager().getApplicationIcon(option.pkg);
                    runOnUiThread(()->{if(!isDestroyed()&&choices.contains(btn)){
                        logo.setImageDrawable(icon);
                        if(icon.getConstantState()!=null)serviceIcons.put(option.pkg,icon.getConstantState());
                    }});
                }catch(Exception ignored){}});
            }
            add(btn,logo,px(13),px(11),px(31),px(31));
            TextView text=label(15,option.service);text.setTextColor(white);
            text.setTypeface(Typeface.create("sans-serif-medium",0));
            add(btn,text,px(55),0,px(139),px(53));
            glass(btn,15,false,true);
            btn.setFocusable(true);btn.setClickable(true);btn.setContentDescription("Abrir em "+option.service);
            choices.add(btn);
            btn.setOnFocusChangeListener((v,on)->{
                if(on){
                    choice=choices.indexOf(v);
                    v.post(()->{if(v.hasFocus())rail.smoothScrollTo(Math.max(0,Math.min(v.getLeft()-px(12),Math.max(rail.getScrollX(),v.getRight()+px(12)-rail.getWidth()))),0);});
                    notice.setText(option.pkg==null?"Aplicativo não instalado ou não identificado nesta TV.":option.extra?"Confira no Prime Video se é preciso assinar um canal, alugar ou comprar.":"Confira a disponibilidade e o acesso da sua conta no aplicativo.");
                }
                glass(btn,15,on,true);
                text.setTextColor(on?0xff091525:white);
                v.animate().scaleX(on?1.045f:1).scaleY(on?1.045f:1).setDuration(135).start();
            });
            btn.setOnClickListener(v->{if(!leaving&&progress>.85f)play(option);});
        
        return btn;
    }
    void renderTransition(float t){
        progress=t;
        float scale=sourceRect.width()/(float)w;
        float currentScale=scale+(1-scale)*t;
        detail.setScaleX(currentScale);detail.setScaleY(currentScale);
        detail.setTranslationX(sourceRect.left*(1-t));
        detail.setTranslationY((sourceRect.exactCenterY()-scale*h/2f)*(1-t));
        int crop=(int)(Math.max(0,(h-sourceRect.height()/Math.max(.01f,scale))*.5f)*(1-t));
        detail.setClipBounds(t==1?null:new Rect(0,crop,w,h-crop));
        detail.setAlpha(Math.min(1,t*4));
        float content=Math.max(0,(t-.33f)/.67f);
        if(content>0f)chooseDetailTitle();
        infoPanel.setAlpha(content);infoPanel.setTranslationY(px(26)*(1-content));
        scene.setScaleX(1.06f-.06f*t);scene.setScaleY(1.06f-.06f*t);
    }
    void animateDetails(){
        if(transition!=null){transition.removeAllListeners();transition.cancel();}
        transition=android.animation.ValueAnimator.ofFloat(progress,1f);
        transition.setDuration(290);
        transition.setInterpolator(new android.view.animation.PathInterpolator(.22f,.78f,.22f,1f));
        transition.addUpdateListener(v->renderTransition((float)v.getAnimatedValue()));
        transition.start();
    }
    void clearDetail(boolean restore){
        if(detail==null)return;
        if(transition!=null){transition.removeAllListeners();transition.cancel();transition=null;}
        updateProviders=null;updateIptvButton=null;root.removeView(detail);detail=null;scene=null;detailSerial++;detailFrost=null;infoPanel=null;current=null;detailTitleChosen=false;choices.clear();
        bar.setVisibility(View.VISIBLE);weather.setVisibility(View.VISIBLE);
        clock.setVisibility(View.VISIBLE);date.setVisibility(View.VISIBLE);
        showFamily(fullAgenda);updateWidgets(true);
        if(restore){
            restoreHomeSurface();
            if(origin==null||!origin.isAttachedToWindow()||!origin.requestFocus())tabs[mode].requestFocus();
        }
        origin=null;schedule();
        String query=returnQuery;returnQuery=null;
        if(restore){
            if(query!=null)searchContent(query,returnPosition);
            if(changedDuringDetails||!loaded||needsRefresh){
                changedDuringDetails=false;deferRefresh();
            }
        }
    }


    int targetWidth(){
        long mb=Runtime.getRuntime().maxMemory()/1048576L;
        return Math.min(w,mb>=384?3840:mb>=128?1920:1280);
    }
    Bitmap decodeWide(File file,int target){
        BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(file.getPath(),o);
        if(o.outWidth<1||o.outHeight<1||o.outWidth<o.outHeight)return null;
        o.inJustDecodeBounds=false;o.inSampleSize=1;
        while(o.outWidth/(2*o.inSampleSize)>=target||
              (long)o.outWidth*o.outHeight/o.inSampleSize/o.inSampleSize>(long)target*target)
            o.inSampleSize*=2;
        o.inScaled=false;
        return BitmapFactory.decodeFile(file.getPath(),o);
    }
    Bitmap wideArt(Pick p)throws Exception{
        int target=targetWidth();
        File dir=artDir();dir.mkdirs();
        File file=new File(dir,UUID.nameUUIDFromBytes(("wide9"+p.url).getBytes("UTF-8"))+".img");
        if(file.isFile()&&System.currentTimeMillis()-file.lastModified()<604800000L){
            Bitmap hit=decodeWide(file,target);if(hit!=null)return hit;
        }
        Bitmap best=null;
        if(p.imdb!=null){
            File tmp=File.createTempFile("wide",".tmp",dir);
            try{
                HttpURLConnection c=(HttpURLConnection)new URL("https://images.metahub.space/background/large/"+p.imdb+"/img").openConnection();
                c.setConnectTimeout(3200);c.setReadTimeout(6500);
                try(InputStream in=c.getInputStream();OutputStream out=new BufferedOutputStream(new FileOutputStream(tmp))){
                    int count,total=0;byte[] bytes=new byte[32768];
                    while((count=in.read(bytes))>=0){
                        total+=count;if(total>12000000)throw new IOException();
                        out.write(bytes,0,count);
                    }
                }finally{c.disconnect();}
                best=decodeWide(tmp,target);
                if(best!=null)tmp.renameTo(file);
            }catch(IOException ignored){}finally{tmp.delete();}
        }
        if(best==null||best.getWidth()<target*.84){
            try{
                Bitmap alt=cover(p,target);
                if(alt!=null&&alt.getWidth()>alt.getHeight()&&(best==null||alt.getWidth()>best.getWidth())){
                    best=alt;
                    File temp=File.createTempFile("wide",".tmp",dir);
                    try(FileOutputStream out=new FileOutputStream(temp)){best.compress(Bitmap.CompressFormat.JPEG,97,out);}
                    if(!temp.renameTo(file))temp.delete();
                }
            }catch(Exception ignored){}
        }
        if(best==null)best=asset(p,"fallback9",target);
        if(best!=null&&best.getWidth()>target*1.2f){
            best=Bitmap.createScaledBitmap(best,target,Math.max(1,Math.round(target*(float)best.getHeight()/best.getWidth())),true);
        }
        if(best!=null)best.prepareToDraw();
        return best;
    }

    void play(Pick p){
        if(p.unconfirmed){message("Disponibilidade não confirmada nos aplicativos da TV.");return;}
        if(p.pkg==null){message("Aplicativo não identificado na TV: "+p.service);return;}
        if(p.url.startsWith("vibe-iptv-suggest://")){
            String appName=iptvAppName(p.pkg);
            Intent app=getPackageManager().getLeanbackLaunchIntentForPackage(p.pkg);
            if(app==null)app=getPackageManager().getLaunchIntentForPackage(p.pkg);
            if(app!=null){message("Busque por "+p.title+" no "+appName);open(app);}
            else message(appName+" indisponível");
            return;
        }
        if(p.service.equals("IPTV")||p.url.startsWith("vibe-iptv://")){
            if(current==null||confirmedOption(current)==null||!confirmedOption(current).url.equals(p.url)){message("Título sem confirmação no IPTV");return;}
            String prefPkg=preferredIptvPkg();
            String pkg=!prefPkg.isEmpty()?prefPkg:(p.pkg!=null?p.pkg:"");
            String appName=iptvAppName(pkg);
            String stream=m3uStreams.get(p.url);
            if(stream!=null&&!stream.isEmpty()){
                if(pkg!=null&&!pkg.isEmpty())try{startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(stream),"video/*").setPackage(pkg));return;}catch(Exception ignored){}
                try{startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(stream),"video/*"));return;}catch(Exception ignored){}
            }
            if(pkg==null||pkg.isEmpty()){message("Nenhum app de IPTV instalado na TV");return;}
            Intent app=getPackageManager().getLeanbackLaunchIntentForPackage(pkg);if(app==null)app=getPackageManager().getLaunchIntentForPackage(pkg);if(app!=null){message("Busque por "+p.title+" no "+appName);open(app);}else message(appName+" indisponível");return;
        }
        if(p.url.startsWith("https://www.themoviedb.org/")){Intent app=getPackageManager().getLeanbackLaunchIntentForPackage(p.pkg);if(app==null)app=getPackageManager().getLaunchIntentForPackage(p.pkg);if(app!=null){message("Busque por "+p.title+" no "+p.service);open(app);}else message("Aplicativo indisponível");return;}
        try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(p.url)).setPackage(p.pkg));}
        catch(Exception ex){
            Intent app=getPackageManager().getLeanbackLaunchIntentForPackage(p.pkg);
            if(app==null)app=getPackageManager().getLaunchIntentForPackage(p.pkg);
            if(app!=null){message("Busque por "+p.title+" no "+p.service);open(app);}
            else message("Não foi possível abrir "+p.service);
        }
    }


    static class Shelf {
        String name,hint; int y,col;
        List<Pick> items=new ArrayList<>();
        List<FrameLayout> cells=new ArrayList<>();
        FrameLayout rail;
        ObjectAnimator motion;
        Shelf(String name,String hint){this.name=name;this.hint=hint;}
    }
    List<Shelf> shelves=new ArrayList<>();
    List<TextView> shelfLabels=new ArrayList<>();
    List<Shelf> sections(List<Pick> index,int page,Taste taste,int day,String viewer){
        Set<String> favorites=prefs.getStringSet(viewer+".list",Collections.emptySet());
        Set<String> seen=prefs.getStringSet(viewer,Collections.emptySet()),unique=new HashSet<>();
        Shelf saved=new Shelf("Minha lista","Segure OK em um pôster para criar ou editar listas.");
        Shelf suggested=new Shelf("Sugestões para você","");
        Shelf recent=new Shelf("Mais recentes","");
        Shelf done=new Shelf("Já assisti","Marque Já assisti nos detalhes de um título.");
        Shelf thrills=new Shelf("Ação e aventura","");
        Shelf puzzle=new Shelf("Mistérios e suspense","");
        Shelf light=new Shelf("Para descontrair","");
        Shelf explore=new Shelf(page==1?"Todos os filmes":"Todas as séries","");
        ArrayList<Pick> candidates=new ArrayList<>();
        int today=Integer.parseInt(new SimpleDateFormat("yyyyMMdd",Locale.US).format(orbDate()));
        for(Pick p:index){
            String id=contentId(p);
            if(p.kind!=page||!unique.add(id))continue;
            explore.items.add(p);
            if(favorites.contains(id))saved.items.add(p);
            if(seen.contains(id)){done.items.add(p);continue;}
            candidates.add(p);
            if(p.fresh>0&&premiere(p)<=today)recent.items.add(p);
            Set<String> tags=indexedGenres(p);
            if(tags.contains("mystery")||tags.contains("thriller"))puzzle.items.add(p);
            else if(tags.contains("comedy")||tags.contains("family"))light.items.add(p);
            else if(tags.contains("adventure")||tags.contains("action"))thrills.items.add(p);
        }
        Collections.sort(explore.items,(x,y)->x.titleKey().compareTo(y.titleKey()));
        Collections.sort(recent.items,(x,y)->Integer.compare(premiere(y),premiere(x)));
        if(recent.items.size()>40)recent.items=recent.items.subList(0,40);
        suggested.items=highlights(candidates,Collections.emptyList(),taste,day);
        if(suggested.items.isEmpty())suggested.items.addAll(candidates);
        if(suggested.items.size()>24)suggested.items=suggested.items.subList(0,24);
        ArrayList<Shelf> result=new ArrayList<>();
        if(explore.items.isEmpty()){explore.hint="Carregando catálogo…";result.add(explore);return result;}
        if(!suggested.items.isEmpty())result.add(suggested);
        if(!saved.items.isEmpty())result.add(saved);
        List<String> custom=new ArrayList<>(prefs.getStringSet(viewer+".names",Collections.emptySet()));
        Collections.sort(custom,String.CASE_INSENSITIVE_ORDER);
        for(String name:custom){
            Shelf row=new Shelf(name,"");
            Set<String> ids=prefs.getStringSet(customKey(viewer,name),Collections.emptySet());
            for(Pick p:explore.items)if(ids.contains(contentId(p)))row.items.add(p);
            if(!row.items.isEmpty())result.add(row);
        }
        if(saved.items.isEmpty()&&!suggested.items.isEmpty())result.add(saved);
        if(recent.items.size()>=3&&!recent.items.equals(suggested.items))result.add(recent);
        for(Shelf r:Arrays.asList(thrills,puzzle,light))
            if(r.items.size()>=2&&r.items.size()<candidates.size())result.add(r);
        result.add(done);
        if(explore.items.size()>done.items.size()&&!explore.items.equals(suggested.items))result.add(explore);
        return result;
    }
    void catalogColors(){
        for(TextView t:shelfLabels)t.setTextColor(ink);
        for(TextView t:new TextView[]{clock,date}){
            t.setTextColor(mode==0?Color.WHITE:ink);
            if(mode!=0)t.setShadowLayer(0,0,0,0);
            else t.setShadowLayer(px(3),0,1,Color.BLACK);
        }
    }
    int widgetState=-1;
    android.animation.ValueAnimator widgetMotion;
    void widgetChild(View v,int x,int y,int width,int height){
        FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)v.getLayoutParams();
        lp.leftMargin=px(x);lp.topMargin=px(y);lp.width=px(width);lp.height=px(height);v.setLayoutParams(lp);
    }
    void updateWidgets(boolean force){
        if(weather==null||agenda==null||window==null)return;
        int state=mode!=0?2:window.getScrollY()>px(24)?1:0;
        if(!force&&state==widgetState)return;
        int prevState=widgetState;
        boolean changed=state!=widgetState;widgetState=state;
        boolean compact=state==1, agendaVisible=agenda.getVisibility()==View.VISIBLE;
        if(ramCard!=null){
            if(state!=0){
                root.removeCallbacks(showRamLater);
                ramReady=false;
            }else if(changed&&prevState!=0&&prevState!=-1){
                root.removeCallbacks(showRamLater);
                ramReady=false;
                root.postDelayed(showRamLater,RAM_DELAY);
            }
        }
        boolean ramShow=ramCard!=null&&!agendaVisible&&ramAllowed(state);
        animateRam(ramShow);
        boolean visible=agendaVisible||ramShow;
        int margin=w/20, y=px(state==0?WIDGET_Y:compact?58:68);
        int fullWidth=w-2*margin-(agendaVisible?px(308):ramShow?px(200):0);
        int compactWidth=px(218), compactAgendaWidth=Math.max(px(120),Math.min(px(290),w-2*margin-compactWidth-px(8)));
        for(View v:new View[]{weather,agenda}){
            v.animate().cancel();v.setScaleX(1f);v.setScaleY(1f);v.setTranslationX(0);v.setTranslationY(0);v.setClipBounds(null);
            if(changed||!(v.getBackground() instanceof SurfaceGlass)||((SurfaceGlass)v.getBackground()).focus!=v.hasFocus()){
                glass(v,compact?17:v==weather?20:18,v.hasFocus(),false);
            }
        }
        temp.setTextSize(0,px(compact?15:24));place.setTextSize(0,px(compact?12:13));
        widgetChild(temp,compact?10:17,compact?0:3,compact?77:145,compact?34:30);
        widgetChild(place,compact?89:18,compact?0:31,compact?119:145,compact?34:19);
        place.setAlpha(1f);place.setGravity(Gravity.CENTER_VERTICAL);
        details.setAlpha(compact?0f:1f);
        for(TextView t:hours)t.setAlpha(compact?0f:1f);
        family.setAlpha(compact?0f:1f);
        events.setTranslationY(0);events.setMaxLines(compact?1:2);events.setSingleLine(compact);
        events.setText(compact?fullAgenda.split("\\n",2)[0]:fullAgenda);
        widgetChild(events,compact?12:16,compact?0:25,compact?Math.max(1,Math.round(compactAgendaWidth*540f/h)-24):256,compact?34:46);
        if(widgetMotion!=null)widgetMotion.cancel();
        View[] views={weather,agenda};
        int[][] target={{margin,y,compact?compactWidth:fullWidth,px(compact?34:76)},
            {compact?margin+compactWidth+px(8):w-margin-px(292),y,compact?compactAgendaWidth:px(292),px(compact?34:76)}};
        int[][] start=new int[2][4];
        boolean[] needAnim=new boolean[2];
        for(int i=0;i<2;i++){
            FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)views[i].getLayoutParams();
            start[i]=new int[]{lp.leftMargin,lp.topMargin,lp.width,lp.height};
            needAnim[i]=views[i].getVisibility()==View.VISIBLE&&(start[i][0]!=target[i][0]||start[i][1]!=target[i][1]||start[i][2]!=target[i][2]||start[i][3]!=target[i][3]);
        }
        if(!needAnim[0]&&!needAnim[1]){
            if(agenda.getVisibility()!=View.VISIBLE){
                FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)agenda.getLayoutParams();
                lp.leftMargin=target[1][0];lp.topMargin=target[1][1];lp.width=target[1][2];lp.height=target[1][3];
                agenda.setLayoutParams(lp);
            }
        }else{
            widgetMotion=android.animation.ValueAnimator.ofFloat(0f,1f);
            widgetMotion.setDuration(changed?380:150);
            widgetMotion.setInterpolator(new android.view.animation.PathInterpolator(.22f,.8f,.23f,1f));
            widgetMotion.addUpdateListener(animation->{float f=(Float)animation.getAnimatedValue();
                for(int i=0;i<2;i++){
                    if(!needAnim[i])continue;
                    FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)views[i].getLayoutParams();
                    lp.leftMargin=Math.round(start[i][0]+(target[i][0]-start[i][0])*f);
                    lp.topMargin=Math.round(start[i][1]+(target[i][1]-start[i][1])*f);
                    lp.width=Math.round(start[i][2]+(target[i][2]-start[i][2])*f);
                    lp.height=Math.round(start[i][3]+(target[i][3]-start[i][3])*f);
                    views[i].setLayoutParams(lp);
                }
            });widgetMotion.start();
        }
    }
    void catalogLayout(boolean browsing){
        root.removeCallbacks(rotate);
        if(scroll!=null)scroll.cancel();
        window.scrollTo(0,0);
        
        window.animate().cancel();
        float from=((FrameLayout.LayoutParams)window.getLayoutParams()).topMargin+window.getTranslationY();
        if(!browsing){
            if(contentGrid!=null&&contentGrid!=homeGrid)window.removeView(contentGrid);
            shelves.clear();shelfLabels.clear();rendered="";shownPage=0;contentGrid=homeGrid;
            if(homeGrid!=null){
                if(homeGrid.getParent()==null)add(window,homeGrid,0,px(GRID_Y-TOP),w,homeGrid.getLayoutParams().height);
                homeGrid.setVisibility(View.VISIBLE);
            }
        }
        if(browsing)colorWash();refreshGlass(false);
        wash.animate().cancel();
        wash.animate().alpha(browsing?1f:0f).setDuration(275).start();
        under.setVisibility(browsing?View.GONE:View.VISIBLE);
        scrollShade.setVisibility(browsing?View.GONE:View.VISIBLE);
        for(View v:new View[]{backdrop,sideShade,lowerShade}){
            v.animate().cancel();
            v.setVisibility(View.VISIBLE);
            v.animate().alpha(browsing?0f:1f).setDuration(browsing?245:340).withEndAction(()->{
                if(browsing&&mode!=0)v.setVisibility(View.GONE);
            }).start();
        }
        titleLogo.setVisibility(browsing?View.GONE:View.VISIBLE);
        updateHeroAvailability();
        featured.setVisibility(browsing?View.GONE: titleLogo.getDrawable()!=null?View.INVISIBLE:View.VISIBLE);
        heroTarget.setVisibility(!browsing&&active!=null?View.VISIBLE:View.GONE);
        FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)window.getLayoutParams();
        lp.topMargin=px(browsing?68:TOP);lp.height=h-lp.topMargin-px(16);window.setLayoutParams(lp);window.setClipBounds(browsing?new Rect(0,px(82),w,lp.height):null);
        window.setTranslationY(from-lp.topMargin);
        if(Math.abs(window.getTranslationY())>.1f)window.animate().translationY(0f).setDuration(300)
            .setInterpolator(new android.view.animation.PathInterpolator(.22f,.8f,.23f,1f)).start();
        catalogColors();updateWidgets(true);
        if(!browsing){drawFeature();restoreHomeSurface();schedule();}
    }
    Shelf locate(View f){
        for(Shelf r:shelves)if(r.cells.contains(f))return r;
        return null;
    }
    void enterShelf(){
        if(shownPage!=mode||shelves.isEmpty()){weather.requestFocus();return;}
        Shelf r=shelves.get(Math.min(focusedShelf,shelves.size()-1));r.cells.get(r.col).requestFocus();
    }
    boolean shelfMove(View f,int key){
        Shelf r=locate(f);if(r==null)return false;
        int row=shelves.indexOf(r);
        if(key==19||key==20){
            int next=row+(key==19?-1:1);
            if(next<0)weather.requestFocus();
            else if(next<shelves.size()){
                Shelf other=shelves.get(next);
                int target=Math.max(0,Math.min(other.col,other.items.size()-1));ensureShelfCells(other,target+8);other.cells.get(target).requestFocus();
            }
        }else{
            int col=r.col+(key==21?-1:1);
            if(col>=0&&col<r.items.size()){ensureShelfCells(r,col+8);r.cells.get(col).requestFocus();}
        }
        return true;
    }
    int pitch(){return (w-w/10+px(14))/7;}
    static int shelfOffset(int rowY,int gridHeight,int viewport,int reserved){
        return Math.max(0,Math.min(rowY,gridHeight+reserved-viewport));
    }
    void revealShelf(Shelf r,int col){
        primeLogo(r.items.get(col),true);
        r.col=col;ensureShelfCells(r,col+8);
        int i=shelves.indexOf(r);if(i<0)return;focusedShelf=i;
        int dest=shelfOffset(r.y,contentGrid.getLayoutParams().height,window.getLayoutParams().height,px(90));
        if(scroll!=null)scroll.cancel();
        if(window.getScrollY()!=dest){
            scroll=ObjectAnimator.ofInt(window,"scrollY",window.getScrollY(),dest);
            scroll.setInterpolator(new DecelerateInterpolator());scroll.setDuration(175);scroll.start();
        }
        if(r.motion!=null)r.motion.cancel();
        int x=Math.max(0,Math.min(col-3,r.items.size()-7))*pitch();
        if(r.rail.getScrollX()!=x){
            r.motion=ObjectAnimator.ofInt(r.rail,"scrollX",r.rail.getScrollX(),x);
            r.motion.setDuration(160);r.motion.setInterpolator(new DecelerateInterpolator());r.motion.start();
        }
        warmShelf(r);
        if(i+1<shelves.size())warmShelf(shelves.get(i+1));
    }
    int renderRows(FrameLayout grid,List<Shelf> rows){
        int y=0,step=pitch(),width=step-px(14),height=width*3/2;
        for(Shelf r:rows){
            r.y=y;
            TextView heading=label(15,r.name);heading.setTypeface(Typeface.DEFAULT_BOLD);
            shelfLabels.add(heading);add(grid,heading,w/20,y,w/2,px(25));
            if(r.items.isEmpty()){
                TextView hint=label(12,r.hint);hint.setAlpha(.78f);shelfLabels.add(hint);
                add(grid,hint,w/20+px(151),y,w-px(252),px(25));y+=px(36);continue;
            }
            shelves.add(r);
            r.rail=new FrameLayout(this);r.rail.setClipChildren(true);
            add(grid,r.rail,w/20-px(7),y+px(25),step*7,height+px(36));
            ensureShelfCells(r,shelves.size()<=2?7:3);
            y+=height+px(74);
        }
        for(int i=0;i<Math.min(2,shelves.size());i++)warmShelf(shelves.get(i));
        return Math.max(y,px(80));
    }
    void ensureShelfCells(Shelf r,int target){
        int step=pitch(),width=step-px(14),height=width*3/2;
        int limit=Math.min(r.items.size(),Math.max(target+1,((target/8)+1)*8));
        for(int j=r.cells.size();j<limit;j++){
                int col=j;Pick item=r.items.get(j);
                String svc=displayService(item);
                TextView provider=label(11,svc);provider.setGravity(Gravity.CENTER);provider.setAlpha(.86f);
                shelfLabels.add(provider);add(r.rail,provider,j*step+px(7),height+px(15),width,px(18));
                FrameLayout tile=new FrameLayout(this);tile.setFocusable(true);r.cells.add(tile);
                tile.setBackground(box(0xff192539,8,false));tile.setClipToOutline(true);
                add(r.rail,tile,j*step+px(7),px(8),width,height);
                ImageView img=new ImageView(this);img.setScaleType(ImageView.ScaleType.CENTER_CROP);add(tile,img,0,0,width,height);
                TextView fallback=label(13,item.title);fallback.setTextColor(Color.WHITE);fallback.setSingleLine(false);fallback.setMaxLines(5);
                fallback.setGravity(Gravity.CENTER);fallback.setTypeface(Typeface.DEFAULT_BOLD);
                add(tile,fallback,px(6),px(6),width-px(12),height-px(12));
                View border=new View(this);add(tile,border,0,0,width,height);
                tile.setContentDescription(svc.isEmpty()?item.title:item.title+", "+svc);
                tile.setOnClickListener(v->openDetails(item,v));
                tile.setOnLongClickListener(v->{chooseList(item);return true;});
                tile.setOnFocusChangeListener((v,on)->{
                    v.animate().scaleX(on?1.065f:1f).scaleY(on?1.065f:1f).setDuration(145).start();
                    border.setBackground(ring(8,on));
                    if(on)revealShelf(r,col);
                });
        }
    }
    final Set<String> loadingPosters=new HashSet<>();
    final android.util.LruCache<String,Bitmap> posters=new android.util.LruCache<>(20);
    void fillPoster(FrameLayout tile,Bitmap bmp){
        ImageView img=(ImageView)tile.getChildAt(0);
        if(bmp==null||img.getDrawable()!=null)return;
        img.setImageBitmap(bmp);
        if(bmp.getHeight()>bmp.getWidth())tile.getChildAt(1).setVisibility(View.INVISIBLE);
        else tile.getChildAt(1).setBackgroundColor(0x88000000);
    }
    void warmShelf(Shelf r){
        for(int i=Math.max(0,r.col-7);i<Math.min(r.cells.size(),r.col+9);i++){
            Pick p=r.items.get(i);FrameLayout tile=r.cells.get(i);
            if(i>=r.col-2&&i<=r.col+6)primeLogo(p,false);
            if(((ImageView)tile.getChildAt(0)).getDrawable()!=null)continue;
            Bitmap hit=posters.get(p.url);if(hit!=null){fillPoster(tile,hit);continue;}
            if(!loadingPosters.add(p.url))continue;
            artPool.execute(()->{
                Bitmap img=null;
                try{img=asset(p,"vertical12",336);}catch(Exception ignored){}
                final Bitmap result=img;
                runOnUiThread(()->{
                    loadingPosters.remove(p.url);
                    if(result==null||isDestroyed())return;
                    posters.put(p.url,result);
                    for(Shelf row:shelves)for(int k=0;k<row.cells.size();k++)
                        if(row.items.get(k).url.equals(p.url))fillPoster(row.cells.get(k),result);
                });
            });
        }
    }
    void goTop(){
        if(scroll!=null)scroll.cancel();
        if(window.getScrollY()==0)return;
        scroll=ObjectAnimator.ofInt(window,"scrollY",window.getScrollY(),0);
        scroll.setDuration(190);scroll.setInterpolator(new DecelerateInterpolator());scroll.start();
    }
    void buildCards(FrameLayout grid){
        section=label(14,picks.isEmpty()?"Sem sugestões disponíveis para os aplicativos instalados":shownPage==0?"Em destaque":names[shownPage]+"   /   Nos seus aplicativos");
        add(grid,section,w/20,0,w-w/10,px(23));
        int step=(w-w/10+px(14))/4,width=step-px(14),height=px(94);
        for(int i=0;i<(shownPage==0?Math.min(4,picks.size()):picks.size());i++){
            int j=i;
            FrameLayout f=new FrameLayout(this);
            cards.add(f);add(grid,f,w/20+(i%4)*step,px(29)+i/4*px(115),width,height);
            f.setClipToOutline(true);
            ImageView poster=new ImageView(this);poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
            add(f,poster,0,0,width,height);
            View shadow=new View(this);
            shadow.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0x10000000,0x46000000,0xe8090c14}));
            add(f,shadow,0,0,width,height);
            TextView title=label(15,"");title.setTextColor(Color.WHITE);title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setSingleLine(false);title.setMaxLines(2);title.setGravity(Gravity.BOTTOM);
            add(f,title,px(11),px(29),width-px(22),px(37));
            TextView meta=label(11,"");meta.setTextColor(0xffeeeeee);
            add(f,meta,px(11),px(67),width-px(22),px(20));
            add(f,new View(this),0,0,width,height);
            ImageView badge=new ImageView(this);badge.setScaleType(ImageView.ScaleType.FIT_START);
            add(f,badge,px(90),px(68),px(65),px(18));
            f.setFocusable(true);
            f.setOnFocusChangeListener((a,on)->{
                f.getChildAt(4).setBackground(ring(13,on));
                a.animate().scaleX(on?1.035f:1).scaleY(on?1.035f:1).setDuration(155).start();
                if(on&&!picks.isEmpty()){revealCard(j);warm(j);}
            });
            f.setOnClickListener(v->openDetails(picks.get((start+j)%picks.size()),v));
        }
        updateCards();
    }
    void updateHeroAvailability(){
        if(byline==null)return;
        byline.setText("");
        byline.setCompoundDrawables(null,null,null,null);
        byline.setVisibility(View.GONE);
    }
    final ExecutorService providerLogoWorker=Executors.newFixedThreadPool(3);
    final ExecutorService ageWorker=Executors.newSingleThreadExecutor();
    final ExecutorService rowWorker=Executors.newSingleThreadExecutor();
    final Map<String,Bitmap> providerMarks=new HashMap<>();
    boolean providerMarksLoading; long providerMarksRetry;
    static final String[] markNames={"Netflix","Prime Video","Disney+","HBO Max","Globoplay","Paramount+","Apple TV"};
    static final int[] markIds={8,119,337,1899,307,531,350};
    void loadProviderMarks(){
        if(providerMarksLoading||System.currentTimeMillis()<providerMarksRetry)return;
        providerMarksLoading=true;providerMarksRetry=System.currentTimeMillis()+3600000;
        providerLogoWorker.execute(()->{
            Map<String,Bitmap> loaded=new HashMap<>();
            try{
                String token=discoveryToken();
                for(String type:new String[]{"movie","tv"}){
                    JSONArray results=discoveryJson("watch/providers/"+type+"?language=pt-BR&watch_region=BR",token).getJSONArray("results");
                    for(int i=0;i<results.length();i++){
                        JSONObject item=results.getJSONObject(i);int id=item.optInt("provider_id");
                        for(int k=0;k<markIds.length;k++)if(id==markIds[k]&&!loaded.containsKey(markNames[k])){
                            String path=item.optString("logo_path");if(!path.startsWith("/"))continue;
                            try{
                                HttpURLConnection c=(HttpURLConnection)new URL("https://image.tmdb.org/t/p/w185"+path).openConnection();
                                c.setConnectTimeout(5000);c.setReadTimeout(5000);
                                try(InputStream in=c.getInputStream()){Bitmap raw=scaled(in,185);Bitmap mark=transparentProviderMark(raw);if(mark!=null)loaded.put(markNames[k],mark);}finally{c.disconnect();}
                            }catch(Exception ignored){}
                        }
                    }
                }
            }catch(Exception ignored){}
            runOnUiThread(()->{if(isDestroyed())return;providerMarksLoading=false;providerMarks.putAll(loaded);refreshAvailabilityMarks();});
        });
    }
    Bitmap transparentProviderMark(Bitmap raw){
        if(raw==null)return null;
        int w=raw.getWidth(),h=raw.getHeight();int[] pixels=new int[w*h];raw.getPixels(pixels,0,w,0,0,w,h);
        int bg=pixels[0];boolean transparent=Color.alpha(bg)<32;
        if(!transparent){
            for(int c:new int[]{pixels[w-1],pixels[(h-1)*w],pixels[w*h-1]})if(colorDistance(c,bg)>45)return null;
        }
        int l=w,t=h,r=-1,b=-1;
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int i=y*w+x,c=pixels[i];int alpha=transparent?Color.alpha(c):Math.min(255,Math.max(0,(colorDistance(c,bg)-18)*5));
            alpha=Math.min(alpha,Color.alpha(c));pixels[i]=Color.argb(alpha,255,255,255);
            if(alpha>60){l=Math.min(l,x);r=Math.max(r,x);t=Math.min(t,y);b=Math.max(b,y);}
        }
        if(r<l||b<t)return null;
        Bitmap mask=Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888);
        return Bitmap.createBitmap(mask,l,t,r-l+1,b-t+1);
    }
    int colorDistance(int a,int b){return Math.max(Math.abs(Color.red(a)-Color.red(b)),Math.max(Math.abs(Color.green(a)-Color.green(b)),Math.abs(Color.blue(a)-Color.blue(b))));}
    void refreshAvailabilityMarks(){
        updateHeroAvailability();
        if(!picks.isEmpty())for(int i=0;i<cards.size();i++)availabilityMark((TextView)cards.get(i).getChildAt(3),picks.get((start+i)%picks.size()),11);
    }
    final Map<String,List<String>> homeProviders=new HashMap<>();
    final Set<String> homeProviderPending=new HashSet<>();
    final Map<String,Long> homeProviderRetry=new HashMap<>();
    static boolean officialService(String name){
        return Arrays.asList(markNames).contains(name);
    }
    void addOfficial(Map<String,Pick> result,Pick candidate){
        if(!officialService(candidate.service))return;
        String pkg=installed.get(candidate.service);
        if(pkg==null||pkg.isEmpty())return;
        Pick item=candidate.copy();item.pkg=pkg;
        item.unconfirmed=false;
        Pick old=result.get(item.service);
        if(old==null||(!directProvider(old)&&directProvider(item)))result.put(item.service,item);
    }
    /** Retorna apenas o nome de um app de streaming/IPTV instalado na TV em O(1) (sem travar a UI thread). */
    String displayService(Pick p){
        if(p==null)return "";
        if((officialService(p.service)||p.service.equals("IPTV"))&&p.pkg!=null&&!p.pkg.isEmpty()){
            if(p.service.equals("IPTV")){String prefPkg=preferredIptvPkg();return iptvAppName(!prefPkg.isEmpty()?prefPkg:p.pkg);}
            return p.service;
        }
        String key=p.kind+"|"+p.url;
        List<String> remote=homeProviders.get(key);
        if(remote!=null)for(String name:remote){
            if(officialService(name)&&installed.get(name)!=null)return name;
        }
        Pick iptv=confirmedIptv.get(key);
        if(iptv!=null){String prefPkg=preferredIptvPkg();return iptvAppName(!prefPkg.isEmpty()?prefPkg:iptv.pkg);}
        return "";
    }
    static String normalizeTmdbProvider(int pid,String raw){
        for(int k=0;k<markIds.length;k++)if(pid==markIds[k]||(k==3&&pid==384))return markNames[k];
        if(raw==null)return "";
        String n=raw.toLowerCase(Locale.ROOT).trim();
        // Ignora canais add-on vendidos dentro de outro app (ex.: "HBO Max Amazon Channel")
        if(n.contains("channel")||n.contains("with amazon")||n.contains("with prime")||n.contains("with apple")||n.contains("with roku")||n.contains("bundle"))return "";
        if(n.contains("netflix"))return "Netflix";
        if(n.contains("prime video")||n.contains("amazon prime"))return "Prime Video";
        if(n.contains("disney"))return "Disney+";
        if(n.contains("hbo max")||n.equals("max")||n.startsWith("max "))return "HBO Max";
        if(n.contains("globoplay"))return "Globoplay";
        if(n.contains("paramount"))return "Paramount+";
        if(n.contains("apple tv"))return "Apple TV";
        return "";
    }
    ArrayList<Pick> detailStreams(Pick p){
        LinkedHashMap<String,Pick> result=new LinkedHashMap<>();
        // Apenas serviços que estão instalados na TV
        if(p.pkg!=null&&!p.pkg.isEmpty()&&officialService(p.service))addOfficial(result,p);
        for(Pick fixed:catalog())if(sameTitle(p,fixed)&&installed.get(fixed.service)!=null)addOfficial(result,fixed);
        for(Pick item:providerIndex)if(officialService(item.service)&&item.pkg!=null&&sameTitle(p,item))addOfficial(result,item);
        List<String> remote=homeProviders.get(p.kind+"|"+p.url);
        if(remote!=null)for(String rawName:remote){
            String name=normalizeTmdbProvider(0,rawName);
            if(name.isEmpty()||result.containsKey(name)||name.equals("IPTV"))continue;
            String pkg=installed.get(name);
            if(pkg==null||pkg.isEmpty())continue;
            Pick item=new Pick(name,p.kind,p.title,"https://www.themoviedb.org/"+(p.kind==1?"movie":"tv")+"/"+(p.tmdb==null?"":p.tmdb));
            item.pkg=pkg;result.put(name,item);
        }
        return new ArrayList<>(result.values());
    }
    void resolveHomeProviders(Pick p){
        String key=p.kind+"|"+p.url;
        if(homeProviderPending.contains(key)||System.currentTimeMillis()<homeProviderRetry.getOrDefault(key,0L))return;
        String cached=prefs.getString("providers62."+key,"");
        if(!cached.isEmpty()&&!homeProviders.containsKey(key))try{JSONArray a=new JSONArray(cached);List<String> old=new ArrayList<>();for(int i=0;i<a.length();i++){String nm=normalizeTmdbProvider(0,a.getString(i));if(!nm.isEmpty()&&!old.contains(nm))old.add(nm);}homeProviders.put(key,old);}catch(Exception ignored){}
        String token=discoveryToken();if(token.isEmpty()){homeProviderRetry.put(key,System.currentTimeMillis()+120000L);return;}
        homeProviderPending.add(key);
        providerLogoWorker.execute(()->{
            List<String> names=new ArrayList<>();boolean success=false;
            try{
                String type=p.kind==1?"movie":"tv",id=p.tmdb;
                if(id==null||!id.matches("[1-9][0-9]*")){
                    if(p.imdb!=null&&p.imdb.matches("tt[0-9]+")){
                        JSONArray found=discoveryJson("find/"+p.imdb+"?external_source=imdb_id",token).optJSONArray(type+"_results");
                        if(found!=null&&found.length()>0)id=found.getJSONObject(0).optString("id");
                    }
                }
                if(id==null||!id.matches("[1-9][0-9]*")){
                    JSONArray found=discoveryJson("search/"+type+"?language=pt-BR&query="+URLEncoder.encode(p.title,"UTF-8"),token).optJSONArray("results");
                    if(found!=null)for(int i=0;i<found.length();i++){
                        JSONObject candidate=found.getJSONObject(i);
                        String title=candidate.optString(p.kind==1?"title":"name"),original=candidate.optString(p.kind==1?"original_title":"original_name");
                        String date=candidate.optString(p.kind==1?"release_date":"first_air_date");
                        if(matchYear(p)!=0&&date.length()>=4&&!date.startsWith(String.valueOf(matchYear(p))))continue;
                        if(plain(title).equals(p.titleKey())||plain(original).equals(p.titleKey())){id=candidate.optString("id");break;}
                    }
                }
                if(id!=null&&id.matches("[1-9][0-9]*")){
                    JSONObject regions=discoveryJson(type+"/"+id+"/watch/providers",token).getJSONObject("results");
                    JSONObject br=regions.optJSONObject("BR");JSONArray list=br==null?null:br.optJSONArray("flatrate");
                    if(list!=null)for(int i=0;i<list.length();i++){
                        JSONObject item=list.getJSONObject(i);int pid=item.optInt("provider_id");
                        String name=normalizeTmdbProvider(pid,item.optString("provider_name",""));
                        if(!name.isEmpty()&&!names.contains(name))names.add(name);
                    }
                    success=true;
                }
            }catch(Exception ignored){}
            final boolean ok=success;
            runOnUiThread(()->{if(isDestroyed())return;homeProviderPending.remove(key);homeProviderRetry.put(key,System.currentTimeMillis()+(ok?3600000L:120000L));if(ok&&!names.isEmpty()){homeProviders.put(key,names);prefs.edit().putString("providers62."+key,new JSONArray(names).toString()).apply();}refreshAvailabilityMarks();if(updateProviders!=null)updateProviders.run();});
        });
    }
    Drawable iptvMark(int size){
        int h=px(size+4),w=px(size+7);Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(b);Paint paint=new Paint(3);paint.setColor(Color.WHITE);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(Math.max(1,px(1)));c.drawRoundRect(new RectF(1,1,w-1,h*.75f),px(2),px(2),paint);c.drawLine(w*.32f,h-1,w*.68f,h-1,paint);c.drawLine(w*.5f,h*.75f,w*.5f,h-1,paint);paint.setStyle(Paint.Style.FILL);Path triangle=new Path();triangle.moveTo(w*.4f,h*.2f);triangle.lineTo(w*.4f,h*.55f);triangle.lineTo(w*.65f,h*.375f);triangle.close();c.drawPath(triangle,paint);Drawable d=new BitmapDrawable(getResources(),b);d.setBounds(0,0,w,h);return d;
    }
    static boolean directProvider(Pick p){
        if(p.sourceOnly)return false;
        String u=p.url.toLowerCase(Locale.ROOT);
        switch(p.service){
            case "Netflix":return u.startsWith("https://www.netflix.com/");
            case "Prime Video":return u.startsWith("https://www.primevideo.com/");
            case "Disney+":return u.startsWith("https://www.disneyplus.com/");
            case "HBO Max":return u.startsWith("https://www.hbomax.com/")||u.startsWith("https://www.max.com/");
            case "Globoplay":return u.startsWith("https://globoplay.globo.com/");
            case "Paramount+":return u.startsWith("https://www.paramountplus.com/")||u.startsWith("https://www.intl.paramountplus.com/");
            case "Apple TV":return u.startsWith("https://tv.apple.com/");
            default:return false;
        }
    }
    void availabilityMark(TextView view,Pick pick,int size){
        view.setTextColor(Color.WHITE);view.setShadowLayer(px(3),0,px(1),Color.BLACK);view.setBackground(null);
        view.setCompoundDrawables(null,null,null,null);view.setCompoundDrawablePadding(px(5));
        LinkedHashSet<String> services=new LinkedHashSet<>();
        resolveHomeProviders(pick);
        for(Pick option:detailStreams(pick))services.add(option.service);
        Drawable mark=null;String service="";
        for(String name:services){
            Bitmap logo=providerMarks.get(name);
            if(logo!=null){mark=new BitmapDrawable(getResources(),logo);int height=px(size+4);mark.setBounds(0,0,Math.min(px(76),Math.max(1,height*logo.getWidth()/logo.getHeight())),height);}

            if(mark!=null){service=name;break;}
        }
        if(service.isEmpty()&&!services.isEmpty())service=services.iterator().next();
        String line=service.isEmpty()?"":mark==null||service.equals("IPTV")?"Disponível em "+service:"Disponível em";
        view.setText(line);view.setCompoundDrawables(null,null,mark,null);view.setContentDescription(service.isEmpty()?"":"Disponível em "+service);
        ViewGroup.LayoutParams params=view.getLayoutParams();if(params!=null){int limit=view==byline?px(460):((View)view.getParent()).getLayoutParams().width-px(22);params.width=Math.min(limit,(int)Math.ceil(view.getPaint().measureText(line))+px(10)+(mark==null?0:mark.getBounds().width()));view.setLayoutParams(params);}
        if(view!=byline&&view.getParent() instanceof FrameLayout){
            FrameLayout card=(FrameLayout)view.getParent();
            if(card.getChildCount()>2&&card.getChildAt(2) instanceof TextView){
                TextView titleView=(TextView)card.getChildAt(2);
                float targetY=line.isEmpty()?px(18):0f;
                titleView.animate().cancel();
                titleView.animate().translationY(targetY).setDuration(180).setInterpolator(new DecelerateInterpolator()).start();
            }
        }
        loadProviderMarks();
    }
    final Map<String,Drawable.ConstantState> serviceIcons=new HashMap<>();
    void updateCards(){
        if(shownPage==0)for(Pick item:picks)if(!item.service.equals("IPTV"))resolveHomeProviders(item);
        for(int i=0;i<cards.size();i++){
            FrameLayout f=cards.get(i);
            Pick p=picks.get((start+i)%picks.size());
            int color=Color.HSVToColor(new float[]{Math.abs(p.title.hashCode()%360),.66f,.47f});
            GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.BL_TR,
                    new int[]{0xff101526,color,0xff91a6ba});
            bg.setCornerRadius(px(13));f.setBackground(bg);
            ImageView img=(ImageView)f.getChildAt(0);
            if(!p.url.equals(img.getTag())||img.getDrawable()==null)img.setImageBitmap(artCache.get(p.url));
            img.setTag(p.url);
            ((TextView)f.getChildAt(2)).setText(p.title);
            ImageView badge=(ImageView)f.getChildAt(5);
            badge.setImageDrawable(null);badge.setVisibility(View.GONE);
            availabilityMark((TextView)f.getChildAt(3),p,11);
            String svc=displayService(p);
            f.setContentDescription(svc.isEmpty()?p.title:p.title+", "+svc);
            if(i<4){primeLogo(p,false);loadArt(p);}
        }
    }
    void loadArt(Pick p){
        if(artCache.get(p.url)!=null||!fetching.add(p.url))return;
        artPool.execute(()->{
            try{
                Bitmap bmp=asset(p,"card",384);
                if(bmp!=null)artCache.put(p.url,bmp);
            }catch(Exception ignored){}
            finally{runOnUiThread(()->{
                fetching.remove(p.url);
                if(isDestroyed())return;
                
                for(FrameLayout f:cards){
                    ImageView img=(ImageView)f.getChildAt(0);
                    if(p.url.equals(img.getTag()))img.setImageBitmap(artCache.get(p.url));
                }
            });}
        });
    }
    Bitmap scaled(InputStream in,int size)throws IOException{
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        byte[] buf=new byte[8192];int count;
        while((count=in.read(buf))!=-1){
            if(data.size()+count>(size>=1024?8000000:3000000))return null;
            data.write(buf,0,count);
        }
        byte[] bytes=data.toByteArray();
        BitmapFactory.Options opt=new BitmapFactory.Options();opt.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(bytes,0,bytes.length,opt);
        if(opt.outWidth<=0||opt.outHeight<=0)return null;
        opt.inJustDecodeBounds=false;opt.inSampleSize=1;
        while(Math.max(opt.outWidth,opt.outHeight)/opt.inSampleSize>size*1.65||
              (long)opt.outWidth*opt.outHeight/opt.inSampleSize/opt.inSampleSize>(long)size*size*2)opt.inSampleSize*=2;
        return BitmapFactory.decodeByteArray(bytes,0,bytes.length,opt);
    }
    
    File artDir(){return new File(getCacheDir(),"art6");}
    void trimArt(){
        File[] files=artDir().listFiles();if(files==null)return;
        Arrays.sort(files,(a,b)->Long.compare(b.lastModified(),a.lastModified()));
        long bytes=0;for(File f:files)if(f.getName().endsWith(".img")){
            bytes+=f.length();if(bytes>48L*1024*1024)f.delete();
        }
    }
    Bitmap asset(Pick p,String type,int size)throws Exception{
        File dir=artDir();dir.mkdirs();
        File file=new File(dir,UUID.nameUUIDFromBytes((type+p.url).getBytes("UTF-8"))+".img");
        if(file.isFile()&&System.currentTimeMillis()-file.lastModified()<1209600000L){
            Bitmap b=BitmapFactory.decodeFile(file.getPath());
            if(b!=null)return b;
        }
        Bitmap b=null;
        boolean logo=type.equals("logo");
        if(!logo&&type.equals("card")){
            Bitmap big=large.get(p.url);
            if(big!=null)b=Bitmap.createScaledBitmap(big,384,Math.max(1,384*big.getHeight()/big.getWidth()),true);
        }
        if(b==null&&p.imdb!=null){
            try{
                URL url=new URL("https://images.metahub.space/"+(logo?"logo":type.equals("vertical12")?"poster":"background")+"/medium/"+p.imdb+"/img");
                HttpURLConnection c=(HttpURLConnection)url.openConnection();
                c.setConnectTimeout(2300);c.setReadTimeout(3500);
                try(InputStream in=c.getInputStream()){b=scaled(in,size);}finally{c.disconnect();}
            }catch(Exception ignored){}
        }
        if(b==null&&!logo){
            if(type.equals("vertical12")&&p.vertical!=null&&!p.vertical.isEmpty()){
                Pick alt=new Pick(p.service,p.kind,p.title,p.url,p.vertical);alt.pkg=p.pkg;p=alt;
            }
            if(p.art!=null&&p.art.startsWith("content://")){
                Uri u=Uri.parse(p.art);
                ProviderInfo source=getPackageManager().resolveContentProvider(u.getAuthority(),0);
                if(source!=null&&source.packageName.equals(p.pkg))
                    try(InputStream in=getContentResolver().openInputStream(u)){if(in!=null)b=scaled(in,size);}
            }else b=cover(p,size);
        }
        if(b!=null){
            try{
                File temp=File.createTempFile("img",".tmp",dir);
                try(FileOutputStream out=new FileOutputStream(temp)){b.compress(logo?Bitmap.CompressFormat.PNG:Bitmap.CompressFormat.JPEG,88,out);}
                if(!temp.renameTo(file))temp.delete();
            }catch(IOException ignored){}
        }
        return b;
    }
    void warm(int index){
        primeLogo(picks.get((start+index)%picks.size()),true);
        int rowStart=(index/4)*4;
        for(int j=rowStart;j<Math.min(cards.size(),rowStart+8);j++)loadArt(picks.get((start+j)%picks.size()));
    }

    Bitmap cover(Pick p,int size)throws Exception{
        String image=p.art;
        HttpURLConnection c;
        if(image==null||image.isEmpty()){
            c=(HttpURLConnection)new URL(p.url).openConnection();
            c.setConnectTimeout(4500);c.setReadTimeout(5000);
            StringBuilder html=new StringBuilder();
            try(Reader in=new InputStreamReader(c.getInputStream(),"UTF-8")){
                char[] buf=new char[4096];int n;
                while(html.length()<350000&&(n=in.read(buf))>0){
                    html.append(buf,0,n);if(html.indexOf("</head>")>=0)break;
                }
            }finally{c.disconnect();}
            java.util.regex.Matcher tags=java.util.regex.Pattern.compile("(?i)<meta[^>]*og:image[\\x22'][^>]*>").matcher(html);
            if(!tags.find())return null;
            java.util.regex.Matcher value=java.util.regex.Pattern.compile("content=[\\x22']([^\\x22']+)").matcher(tags.group());
            if(!value.find())return null;
            image=value.group(1).replace("&amp;","&");
        }
        if(!image.startsWith("https://"))return null;
        URL url=new URL(image);
        String host=url.getHost().toLowerCase(Locale.ROOT);
        boolean ok=false;
        for(String domain:new String[]{"nflximg.net","nflxso.net","disneyplus.com","disney.com","disney-plus.net","dssott.com","bamgrid.com","hbomax.com","max.com","warnermediacdn.com","wbd.com","globo.com","glbimg.com","paramountplus.com","cbsistatic.com","cbsi.com","amazon.com","media-amazon.com","ssl-images-amazon.com","aiv-cdn.net","primevideo.com","googleusercontent.com","ytimg.com","image.tmdb.org"})
            if(host.equals(domain)||host.endsWith("."+domain))ok=true;
        if(!ok)return null;

        c=(HttpURLConnection)url.openConnection();c.setConnectTimeout(5000);c.setReadTimeout(6000);
        c.setInstanceFollowRedirects(false);
        try(InputStream in=c.getInputStream()){
            return scaled(in,size);
        }finally{c.disconnect();}
    }
}


