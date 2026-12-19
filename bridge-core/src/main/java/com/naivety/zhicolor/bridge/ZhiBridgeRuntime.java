package com.naivety.zhicolor.bridge;

import android.content.*;import android.media.MediaMetadata;import android.net.Uri;import android.os.*;import android.view.*;import android.widget.TextView;import android.graphics.Typeface;
import java.lang.reflect.Field;import java.util.*;import java.util.concurrent.*;
import io.github.libxposed.api.XposedInterface;

/** Runtime gate and exclusive Lyricon input boundary; renderer algorithms stay in the upstream core. */
public final class ZhiBridgeRuntime {
    public interface Input {
        String payload(MediaMetadata metadata, String packageName);
        boolean hasPayload(String packageName);
        String currentLyricInfo(String packageName);
        default void onSettingsChanged(){}
    }
    private static volatile Input input;
    private static volatile Context context;
    private static volatile boolean enabled;
    private static volatile boolean systemMediaWhitelist;
    private static volatile boolean aodMediaSupport;
    private static volatile boolean emptyTitleFallback;
    private static volatile boolean lockscreenLyricEntrance;
    private static volatile Set<String> packages=Collections.emptySet();
    private static volatile String currentPackage="";
    private static volatile boolean started;
    private static volatile int snapshotHash;
    private static volatile boolean snapshotLoaded;
    private static final LyricRuntimeHandoffPolicy lyricHandoff = new LyricRuntimeHandoffPolicy();
    private static long scheduledHandoffDeadline;
    private static String scheduledHandoffPackage = "";
    private static int configFailures;
    private static final Map<MediaMetadata,String> originalLyrics=Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<View,ViewState> views=Collections.synchronizedMap(new WeakHashMap<>());
    private static final ExecutorService worker=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"ZHIColor-config");t.setDaemon(true);return t;});
    private static volatile Handler mainHandler;
    private static volatile long configRevision;
    private static Handler mainHandler(){Handler h=mainHandler;if(h==null){h=new Handler(Looper.getMainLooper());mainHandler=h;}return h;}
    static long configRevision(){return configRevision;}
    public static void setInput(Input value){input=value;if(value==null)lyricHandoff.reset();}
    public static void setCurrentPackage(String value){String next=value==null?"":value;if(!next.equals(currentPackage)){currentPackage=next;lyricHandoff.reset();mainHandler().post(()->{if(!active())restoreViews();lyricsChanged();});}}
    public static boolean enabledFor(String pkg){return enabled&&packages.contains(pkg);}
    static String currentPackage(){return currentPackage;}
    public static boolean isPlayerSelected(String pkg){return pkg!=null&&packages.contains(pkg);}
    public static boolean isCurrentPlayerPackage(String pkg){return pkg!=null&&!pkg.isEmpty()&&pkg.equals(currentPackage)&&enabledFor(pkg);}
    public static boolean enabled(){return enabled;}
    public static boolean systemMediaWhitelistEnabled(){return systemMediaWhitelist;}
    public static boolean aodMediaSupportEnabled(){return aodMediaSupport;}
    public static boolean emptyTitleFallbackEnabled(){return emptyTitleFallback;}
    public static boolean lockscreenLyricEntranceEnabled(){return lockscreenLyricEntrance;}
    public static Set<String> packages(){return new LinkedHashSet<>(packages);}
    public static boolean hasCurrentPayload(){Input i=input;String pkg=currentPackage;return enabledFor(pkg)&&i!=null&&i.hasPayload(pkg);}
    // Resolve a missed native delivery only for the song carried by this card.
    static String currentTrackLyrics(String pkg, String key) {
        Input source = input;
        if (source == null || !isCurrentPlayerPackage(pkg)) return null;
        LyricInfoContract.Payload payload = LyricInfoContract.parse(source.currentLyricInfo(pkg));
        if (!LyricSourcePolicy.accepts(payload)
                || !TrackIdentity.matchesHintKey(key, TrackIdentity.buildKey(payload.songName, payload.artist))) {
            return null;
        }
        return payload.lyric;
    }

    public static boolean active(){
        String pkg=currentPackage;Input i=input;long now=SystemClock.elapsedRealtime();
        boolean result=lyricHandoff.active(pkg,enabledFor(pkg)&&i!=null,i!=null&&i.hasPayload(pkg),now);
        scheduleHandoffRefresh(pkg,lyricHandoff.pendingUntil(pkg,now),now);
        return pkg.equals(currentPackage)&&result;
    }
    public static void beginLyricHandoff(String trackKey){
        String pkg=currentPackage;Input i=input;long now=SystemClock.elapsedRealtime();
        long deadline=lyricHandoff.begin(pkg,enabledFor(pkg)&&i!=null,i!=null&&i.hasPayload(pkg),trackKey,now);
        scheduleHandoffRefresh(pkg,deadline,now);
    }
    public static boolean hasPendingLyricHandoff(){return pendingLyricHandoffUntilElapsedMillis()>0L;}
    public static long pendingLyricHandoffUntilElapsedMillis(){active();return lyricHandoff.pendingUntil(currentPackage,SystemClock.elapsedRealtime());}
    public static void completeLyricHandoff(String expectedPackage){if(isCurrentPlayerPackage(expectedPackage))lyricHandoff.complete(expectedPackage);}
    private static synchronized void scheduleHandoffRefresh(String pkg,long deadline,long now){
        if(deadline<=now||(deadline==scheduledHandoffDeadline&&pkg.equals(scheduledHandoffPackage)))return;
        scheduledHandoffDeadline=deadline;scheduledHandoffPackage=pkg;
        mainHandler().postDelayed(()->{
            if(!pkg.equals(currentPackage)||!lyricHandoff.matchesDeadline(pkg,deadline))return;
            lyricsChanged();
        },Math.max(1L,deadline-now));
    }
    public static synchronized void attach(Context c){
        if(c==null||started)return;started=true;context=c.getApplicationContext()==null?c:c.getApplicationContext();
        Handler handler=mainHandler();
        worker.execute(()->{try{Bundle cached=BridgeSettings.cachedSnapshot(context);if(cached!=null)applyConfig(context,cached,"cache");}catch(Throwable error){android.util.Log.w("ZHIColorDelivery","cached settings unavailable",error);}});
        handler.post(ZhiBridgeRuntime::refresh);
        handler.postDelayed(ZhiBridgeRuntime::refresh,1500);
        handler.postDelayed(ZhiBridgeRuntime::refresh,6000);
        BroadcastReceiver receiver=new BroadcastReceiver(){public void onReceive(Context c,Intent i){
            Bundle snapshot=i.getBundleExtra(BridgeSettings.EXTRA_SNAPSHOT);
            if(snapshot==null)refresh();else worker.execute(()->{try{applyConfig(context,snapshot,"broadcast");}catch(Throwable error){android.util.Log.w("ZHIColorDelivery","settings broadcast failed",error);}});
        }};
        IntentFilter filter=new IntentFilter(BridgeSettings.CHANGED);
        if(Build.VERSION.SDK_INT>=33)context.registerReceiver(receiver,filter,BridgeSettings.PERMISSION,null,Context.RECEIVER_EXPORTED);
        else context.registerReceiver(receiver,filter,BridgeSettings.PERMISSION,null);
        BroadcastReceiver packagesChanged=new BroadcastReceiver(){public void onReceive(Context c,Intent i){MusicAppCatalog.invalidate();refresh();handler.postDelayed(ZhiBridgeRuntime::refresh,5500);}};
        IntentFilter packageFilter=new IntentFilter();packageFilter.addAction(Intent.ACTION_PACKAGE_ADDED);packageFilter.addAction(Intent.ACTION_PACKAGE_REMOVED);packageFilter.addAction(Intent.ACTION_PACKAGE_CHANGED);packageFilter.addAction(Intent.ACTION_PACKAGE_DATA_CLEARED);packageFilter.addDataScheme("package");
        if(Build.VERSION.SDK_INT>=33)context.registerReceiver(packagesChanged,packageFilter,Context.RECEIVER_EXPORTED);else context.registerReceiver(packagesChanged,packageFilter);
        IntentFilter unlock=new IntentFilter(Intent.ACTION_USER_UNLOCKED);
        if(Build.VERSION.SDK_INT>=33)context.registerReceiver(new BroadcastReceiver(){public void onReceive(Context c,Intent i){refresh();}},unlock,Context.RECEIVER_EXPORTED);else context.registerReceiver(new BroadcastReceiver(){public void onReceive(Context c,Intent i){refresh();}},unlock);
    }
    public static void refresh(){Context c=context;if(c==null)return;worker.execute(()->{try{
        Bundle snapshot=c.getContentResolver().call(Uri.parse("content://"+BridgeSettings.CONFIG_AUTHORITY),"snapshot",null,null);
        if(snapshot==null)throw new IllegalStateException("empty settings snapshot");
        applyConfig(c,snapshot,"provider");
        configFailures=0;
    }catch(Throwable error){
        android.util.Log.w("ZHIColorDelivery","settings snapshot failed; cached="+snapshotLoaded,error);
        int attempt=++configFailures;
        if(attempt<=5)mainHandler().postDelayed(ZhiBridgeRuntime::refresh,Math.min(1000L<<attempt,30000L));
    }});}
    private static void applyConfig(Context c,Bundle snapshot,String source){
        // Both content styles share the provider and native media-session contract.
        boolean next=snapshot.getBoolean(BridgeSettings.MASTER,false);
        ArrayList<String> list=snapshot.getStringArrayList(BridgeSettings.APPS);Set<String> allowed=list==null?Collections.emptySet():new LinkedHashSet<>(list);
        Bundle controls=snapshot.getBundle("controls");
        boolean nextSystemMediaWhitelist=controls==null||controls.getBoolean(LyricAppearanceSettings.SYSTEM_MEDIA_WHITELIST,true);
        boolean nextAodMediaSupport=controls==null||controls.getBoolean(LyricAppearanceSettings.AOD_MEDIA_SUPPORT,true);
        boolean nextEmptyTitleFallback=controls==null||controls.getBoolean(LyricAppearanceSettings.EMPTY_TITLE_FALLBACK,true);
        boolean nextLockscreenLyricEntrance=controls==null||controls.getBoolean(LyricAppearanceSettings.LOCKSCREEN_LYRIC_ENTRANCE,true);
        Bundle main=snapshot.getBundle("main");int hash=Objects.hash(next,allowed,stableHash(main),
                stableHash(snapshot.getBundle("debug")),stableHash(controls));
        boolean explicitTranslationReset=snapshot.getBoolean(LyricUiSettings.EXTRA_CLEAR_TRANSLATION_OVERRIDES,false)
                ||snapshot.containsKey(LyricUiSettings.EXTRA_CLEAR_TRANSLATION_PACKAGES);
        if(!snapshotLoaded||hash!=snapshotHash||explicitTranslationReset){
            BridgeSettings.applySnapshot(c,snapshot);LyriconPlayerRegistry.refresh(c);
            enabled=next;
            systemMediaWhitelist=nextSystemMediaWhitelist;
            aodMediaSupport=nextAodMediaSupport;
            emptyTitleFallback=nextEmptyTitleFallback;
            lockscreenLyricEntrance=nextLockscreenLyricEntrance;
            packages=Collections.unmodifiableSet(allowed);snapshotHash=hash;snapshotLoaded=true;configRevision++;
            mainHandler().post(()->{Input observer=input;if(observer!=null)observer.onSettingsChanged();if(!next||!active())restoreViews();SystemUiMetadataPublisher.requestRefresh();android.util.Log.i("ZHIColorDelivery","settings applied enabled="+next+" players="+allowed.size()+" source="+source);LockscreenLyricsModule m=LockscreenLyricsModule.zhiInstance;if(m!=null)m.refreshFromZhiRuntime(next);});}
    }

    static void setStateForTesting(boolean nextEnabled, Set<String> nextPackages) {
        setStateForTesting(nextEnabled, nextEnabled, nextEnabled, nextEnabled, nextEnabled, nextPackages);
    }

    static void setStateForTesting(
            boolean nextEnabled,
            boolean nextSystemMediaWhitelist,
            boolean nextAodMediaSupport,
            boolean nextEmptyTitleFallback,
            Set<String> nextPackages) {
        setStateForTesting(
                nextEnabled,
                nextSystemMediaWhitelist,
                nextAodMediaSupport,
                nextEmptyTitleFallback,
                nextEnabled,
                nextPackages);
    }

    static void setStateForTesting(
            boolean nextEnabled,
            boolean nextSystemMediaWhitelist,
            boolean nextAodMediaSupport,
            boolean nextEmptyTitleFallback,
            boolean nextLockscreenLyricEntrance,
            Set<String> nextPackages) {
        enabled = nextEnabled;
        systemMediaWhitelist = nextSystemMediaWhitelist;
        aodMediaSupport = nextAodMediaSupport;
        emptyTitleFallback = nextEmptyTitleFallback;
        lockscreenLyricEntrance = nextLockscreenLyricEntrance;
        packages = nextPackages == null ? Collections.emptySet() : Collections.unmodifiableSet(new LinkedHashSet<>(nextPackages));
    }
    private static int stableHash(Bundle b){if(b==null)return 0;int h=1;List<String> keys=new ArrayList<>(b.keySet());Collections.sort(keys);for(String key:keys){Object value=b.get(key);h=31*h+Objects.hash(key,value instanceof Bundle?stableHash((Bundle)value):value);}return h;}
    public static void onPlayerTrackChanged(String pkg, String title, String artist) {
        LockscreenLyricsModule module = LockscreenLyricsModule.zhiInstance;
        if (module != null && isCurrentPlayerPackage(pkg)) {
            module.onPlayerTrackChanged(pkg, title, artist);
        }
    }

    public static void lyricsChanged(){
        // Capture a source gap before metadata publication re-enters the guarded native loader.
        active();
        SystemUiMetadataPublisher.requestRefresh();
        LockscreenLyricsModule m=LockscreenLyricsModule.zhiInstance;
        mainHandler().post(()->{if(!active())restoreViews();if(m!=null)m.refreshLyricsFromZhiRuntime(enabled);});
    }
    public static String decorate(MediaMetadata metadata,String pkg){
        if(metadata==null)return null;
        Input i=input;String payload=enabledFor(pkg)&&i!=null?i.payload(metadata,pkg):null;
        synchronized(originalLyrics){
            Bundle data=null;
            try {
                data=metadataBundle(metadata);
                if(payload!=null&&!payload.isEmpty()) {
                    if(originalLyrics.containsKey(metadata)&&payload.equals(data.getString("lyricInfo")))return payload;
                    if(!originalLyrics.containsKey(metadata))originalLyrics.put(metadata,data.getString("lyricInfo"));
                    data.putString("lyricInfo",payload);
                    Parcel parcel=Parcel.obtain();try{metadata.writeToParcel(parcel,0);if(parcel.dataSize()>512*1024){restoreOne(metadata,data);return null;}}finally{parcel.recycle();}
                } else if(originalLyrics.containsKey(metadata))restoreOne(metadata,data);
                return payload;
            }catch(Throwable ignored){if(data!=null&&originalLyrics.containsKey(metadata))restoreOne(metadata,data);return null;}
        }
    }
    private static Bundle metadataBundle(MediaMetadata value)throws Exception {Field f=MediaMetadata.class.getDeclaredField("mBundle");f.setAccessible(true);return (Bundle)f.get(value);}
    private static void restoreOne(MediaMetadata metadata,Bundle data){String old=originalLyrics.remove(metadata);if(old==null)data.remove("lyricInfo");else data.putString("lyricInfo",old);}
    public static void trackClone(MediaMetadata from,MediaMetadata to){if(from==to||to==null)return;synchronized(originalLyrics){if(originalLyrics.containsKey(from))originalLyrics.put(to,originalLyrics.get(from));}}
    private static void restoreMetadata(){synchronized(originalLyrics){for(MediaMetadata metadata:new ArrayList<>(originalLyrics.keySet()))if(metadata!=null)try{restoreOne(metadata,metadataBundle(metadata));}catch(Throwable ignored){}originalLyrics.clear();}}
    public static XposedInterface.Hooker guard(XposedInterface.Hooker hooker,String name){return chain->{
        boolean policy=name.startsWith("onOplus")||name.equals("onAodMediaSupportLookup");
        if(!(policy?enabled&&!packages.isEmpty():active()))return chain.proceed();
        if(policy){for(Object arg:chain.getArgs())if(arg instanceof String){String pkg=(String)arg;if(pkg.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")&&!pkg.equals("com.android.systemui")&&!packages.contains(pkg))return chain.proceed();}}
        Object value=chain.getThisObject();if(value instanceof View&&lyricView((View)value)){View v=(View)value;synchronized(views){if(!views.containsKey(v))views.put(v,new ViewState(v));}}
        return hooker.intercept(chain);
    };}
    static void captureLyricViewState(View v) {
        if (v != null && lyricView(v)) {
            synchronized (views) {
                if (!views.containsKey(v)) views.put(v, new ViewState(v));
            }
        }
    }
    private static boolean lyricView(View v){for(int i=0;i<12&&v!=null;i++){if(v.getClass().getName().contains("LyricsRecyclerView"))return true;android.view.ViewParent p=v.getParent();v=p instanceof View?(View)p:null;}return false;}
    private static void restoreViews(){restoreMetadata();OfficialLyricMotionController.restoreAll();synchronized(views){for(Map.Entry<View,ViewState> e:views.entrySet())if(e.getKey()!=null)e.getValue().restore(e.getKey());views.clear();}}
    private static final class ViewState{
        final float alpha,sx,sy,ty,size,extra,mult;final int l,t,r,b,mt,mb,fadeLength,height;final boolean verticalFade,hasClipToPadding,clipToPadding;final Typeface face;
        ViewState(View v){alpha=v.getAlpha();sx=v.getScaleX();sy=v.getScaleY();ty=v.getTranslationY();verticalFade=v.isVerticalFadingEdgeEnabled();fadeLength=v.getVerticalFadingEdgeLength();if(v instanceof ViewGroup){hasClipToPadding=true;clipToPadding=((ViewGroup)v).getClipToPadding();}else{hasClipToPadding=false;clipToPadding=true;}ViewGroup.LayoutParams lp=v.getLayoutParams();height=lp==null?Integer.MIN_VALUE:lp.height;if(lp instanceof ViewGroup.MarginLayoutParams){mt=((ViewGroup.MarginLayoutParams)lp).topMargin;mb=((ViewGroup.MarginLayoutParams)lp).bottomMargin;}else{mt=Integer.MIN_VALUE;mb=Integer.MIN_VALUE;}l=v.getPaddingLeft();t=v.getPaddingTop();r=v.getPaddingRight();b=v.getPaddingBottom();if(v instanceof TextView){TextView x=(TextView)v;size=x.getTextSize();extra=x.getLineSpacingExtra();mult=x.getLineSpacingMultiplier();face=x.getTypeface();}else{size=extra=mult=0;face=null;}}
        void restore(View v){v.setAlpha(alpha);v.setScaleX(sx);v.setScaleY(sy);v.setTranslationY(ty);v.setPadding(l,t,r,b);if(hasClipToPadding&&v instanceof ViewGroup){((ViewGroup)v).setClipToPadding(clipToPadding);}v.setVerticalFadingEdgeEnabled(verticalFade);v.setFadingEdgeLength(fadeLength);ViewGroup.LayoutParams lp=v.getLayoutParams();if(lp!=null){if(height!=Integer.MIN_VALUE){lp.height=height;}if(mt!=Integer.MIN_VALUE&&lp instanceof ViewGroup.MarginLayoutParams){((ViewGroup.MarginLayoutParams)lp).topMargin=mt;((ViewGroup.MarginLayoutParams)lp).bottomMargin=mb;}}if(v instanceof TextView){TextView x=(TextView)v;x.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,size);x.setTypeface(face);x.setLineSpacing(extra,mult);}v.requestLayout();v.invalidate();}
    }
}
