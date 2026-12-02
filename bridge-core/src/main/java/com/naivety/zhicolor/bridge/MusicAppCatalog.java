package com.naivety.zhicolor.bridge;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.os.SystemClock;
import java.util.*;

public final class MusicAppCatalog {
    public static final class Entry {
        public final String packageName, name;
        public final boolean providerInstalled;
        public Entry(String pkg, String label, boolean provider) { packageName=pkg; name=label; providerInstalled=provider; }
    }
    private static final String PREFIX_PRIMARY="com.naivety.lyricon.";
    private static final String PREFIX_LEGACY="io.github.proify.lyricon.";
    private static final Map<String,List<String>> KNOWN_PROVIDERS=new LinkedHashMap<>();
    private static final Set<String> ALL_KNOWN_PROVIDERS=new LinkedHashSet<>();
    private static List<Entry> cached=Collections.emptyList();
    private static long cachedAt=-1;
    static {
        register("com.netease.cloudmusic", "cmprovider");
        register("com.hihonor.cloudmusic", "cmprovider");
        register("com.apple.android.music", "amprovider");
        register("com.tencent.qqmusic", "qmprovider");
        register("com.tencent.qqmusicpad", "qmhdprovider");
        register("com.kugou.android", "kgprovider");
        register("com.kugou.android.lite", "kgprovider");
        register("cn.kuwo.player", "kwprovider");
        register("com.luna.music", "qishuiprovider");
        register("cn.wenyu.bodian", "bodianprovider");
        register("com.spotify.music", "spotifyprovider");
        register("cn.toside.music.mobile", "lxprovider");
        register("com.ikunshare.music.mobile", "lxprovider");
        register("com.lxnetease.music.mobile", "lxprovider");
        register("com.maxmpz.audioplayer", "paprovider");
        register("com.maxmpz.audioplayer.unlock", "paprovider");
        register("fun.upup.musicfree", "musicfreeprovider");
        register("top.imsyy.splayer.android", "splayerprovider");
        register("org.akanework.gramophone", "gramophoneprovider");
        register("code.name.monkey.retromusic", "retromusicprovider");
        register("app.symfonik.music.player", "symfoniumprovider");
        register("com.trim.music", "feiniuprovider");
        register("com.salt.music", "saltprovider");
        registerUniversal("cloudprovider");
        registerUniversal("meizuprovider");
        registerUniversal("carprovider");
    }
    private static void register(String playerPkg, String suffix) {
        String primary=PREFIX_PRIMARY+suffix;
        String legacy=PREFIX_LEGACY+suffix;
        KNOWN_PROVIDERS.put(playerPkg, Arrays.asList(primary, legacy));
        ALL_KNOWN_PROVIDERS.add(primary);
        ALL_KNOWN_PROVIDERS.add(legacy);
    }
    private static void registerUniversal(String suffix) {
        ALL_KNOWN_PROVIDERS.add(PREFIX_PRIMARY+suffix);
        ALL_KNOWN_PROVIDERS.add(PREFIX_LEGACY+suffix);
    }
    public static Set<String> knownProviderPackages() {
        return Collections.unmodifiableSet(ALL_KNOWN_PROVIDERS);
    }
    public static boolean isLyriconProvider(Context c,String pkg) {
        try {ApplicationInfo info=c.getPackageManager().getApplicationInfo(pkg,PackageManager.GET_META_DATA);return ALL_KNOWN_PROVIDERS.contains(pkg)||(info.metaData!=null&&info.metaData.getBoolean("lyricon_module",false));}catch(Exception e){return false;}
    }
    public static synchronized void invalidate() { cachedAt=-1; }
    public static synchronized List<Entry> installed(Context context) {
        long now=SystemClock.elapsedRealtime();
        if(cachedAt>=0 && now-cachedAt<5000) return new ArrayList<>(cached);
        PackageManager pm=context.getPackageManager();
        Map<String,ApplicationInfo> apps=new LinkedHashMap<>();
        for(ApplicationInfo info:pm.getInstalledApplications(PackageManager.GET_META_DATA)) apps.put(info.packageName,info);
        Set<String> music=new LinkedHashSet<>();
        Set<String> providers=new LinkedHashSet<>();
        Set<String> mediaServices=new LinkedHashSet<>();
        for(String action:new String[]{"android.media.browse.MediaBrowserService","androidx.media3.session.MediaLibraryService","androidx.media3.session.MediaSessionService"})
            for(ResolveInfo result:pm.queryIntentServices(new Intent(action),0))if(result.serviceInfo!=null)mediaServices.add(result.serviceInfo.packageName);
        Set<String> audioHandlers=new LinkedHashSet<>();
        for(ResolveInfo result:pm.queryIntentActivities(new Intent(Intent.ACTION_VIEW).setType("audio/*"),0))if(result.activityInfo!=null)audioHandlers.add(result.activityInfo.packageName);
        for(Map.Entry<String,List<String>> e:KNOWN_PROVIDERS.entrySet()) {
            if(apps.containsKey(e.getKey())) music.add(e.getKey());
            for(String providerPkg:e.getValue()) {
                if(apps.containsKey(providerPkg)) { providers.add(e.getKey()); break; }
            }
        }
        for(ApplicationInfo info:apps.values()) {
            Bundle meta=info.metaData;
            if(meta!=null && meta.getBoolean("lyricon_module",false)) {
                int scope=meta.getInt("xposedscope",0);
                if(scope!=0) try {
                    for(String pkg:pm.getResourcesForApplication(info).getStringArray(scope)) {
                        if(apps.containsKey(pkg) && !pkg.equals("com.android.systemui")) {music.add(pkg);providers.add(pkg);}
                    }
                } catch(Exception ignored) {}
                continue;
            }
            if((info.category==ApplicationInfo.CATEGORY_AUDIO&&(mediaServices.contains(info.packageName)||audioHandlers.contains(info.packageName))) && pm.getLaunchIntentForPackage(info.packageName)!=null) music.add(info.packageName);
        }
        Intent intent=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC);
        for(ResolveInfo item:pm.queryIntentActivities(intent,0)) if(item.activityInfo!=null) music.add(item.activityInfo.packageName);
        for(Map.Entry<String,?> e:BridgeSettings.controls(context).getAll().entrySet()) {
            if(!e.getKey().startsWith("provider.") || !(e.getValue() instanceof String))continue;
            String player=e.getKey().substring("provider.".length());String provider=(String)e.getValue();
            if(apps.containsKey(player)){music.add(player);if(apps.containsKey(provider)&&(provider.equals(player)||isLyriconProvider(context,provider)))providers.add(player);}
        }
        List<Entry> result=new ArrayList<>();
        for(String pkg:music) {
            ApplicationInfo info=apps.get(pkg);
            if(info==null || pkg.equals(context.getPackageName()) || (info.metaData!=null && info.metaData.getBoolean("lyricon_module",false))) continue;
            result.add(new Entry(pkg,pm.getApplicationLabel(info).toString(),providers.contains(pkg)));
        }
        result.sort(Comparator.comparing(e->e.name)); cached=result; cachedAt=now;
        return new ArrayList<>(result);
    }
}
