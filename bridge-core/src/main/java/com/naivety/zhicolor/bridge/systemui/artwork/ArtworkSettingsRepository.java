package com.naivety.zhicolor.bridge.systemui.artwork;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcel;
import android.os.ResultReceiver;
import com.naivety.zhicolor.artwork.contract.ArtworkSigningIdentity;
import java.util.function.Consumer;

/**
 * App-side persistence, snapshot export for ZhiConfigProvider, and broadcast dispatch
 * to SystemUI's DynamicArtworkRuntime.
 */
public final class ArtworkSettingsRepository {
    public static final String SNAPSHOT_METHOD = "artwork_snapshot";
    private static final String SYSTEM_UI_PACKAGE = "com.android.systemui";

    private ArtworkSettingsRepository() {}

    public static ArtworkDisplaySettings load(Context context) {
        if (context == null) return ArtworkDisplaySettings.defaults();
        ArtworkDisplaySettings loaded = ArtworkDisplaySettings.load(
                context.getSharedPreferences(ArtworkDisplaySettings.PREFERENCES, Context.MODE_PRIVATE));
        return ensureBuiltInIdentity(context, loaded);
    }

    public static Bundle snapshot(Context context) {
        return load(context).toBundle();
    }

    public static ArtworkDisplaySettings fromSnapshot(Bundle bundle) {
        if (bundle == null || bundle.isEmpty()) return null;
        try {
            return ArtworkDisplaySettings.fromBundle(bundle);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    public static ArtworkDisplaySettings saveAndBroadcast(Context context, ArtworkDisplaySettings candidate) {
        ArtworkDisplaySettings current = load(context);
        ArtworkDisplaySettings withIdentity = ensureBuiltInIdentity(context, candidate);
        long nextRevision = Math.max(current.revision(), withIdentity.revision()) + 1;
        ArtworkDisplaySettings saved = withIdentity.withRevision(nextRevision);
        saved.save(context.getSharedPreferences(ArtworkDisplaySettings.PREFERENCES, Context.MODE_PRIVATE));
        dispatchBroadcast(context, buildChangedIntent(saved));
        return saved;
    }

    public static void broadcastCurrent(Context context, ArtworkDisplaySettings settings) {
        if (context == null || settings == null) return;
        ArtworkDisplaySettings current = ensureBuiltInIdentity(context, settings);
        dispatchBroadcast(context, buildChangedIntent(current));
    }

    public static void requestStatus(Context context, Consumer<Bundle> callback) {
        if (context == null || callback == null) return;
        Handler handler = new Handler(Looper.getMainLooper());
        ResultReceiver local = new ResultReceiver(handler) {
            @Override
            protected void onReceiveResult(int resultCode, Bundle resultData) {
                callback.accept(resultData);
            }
        };
        Parcel parcel = Parcel.obtain();
        ResultReceiver ipcSafe;
        try {
            local.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            ipcSafe = ResultReceiver.CREATOR.createFromParcel(parcel);
        } finally {
            parcel.recycle();
        }
        dispatchBroadcast(context, buildStatusRequestIntent(ipcSafe));
    }

    static Intent buildChangedIntent(ArtworkDisplaySettings settings) {
        Intent intent = new Intent(ArtworkDisplaySettings.ACTION_CHANGED);
        intent.putExtras(settings.toBundle());
        intent.setPackage(SYSTEM_UI_PACKAGE);
        return intent;
    }

    static Intent buildStatusRequestIntent(ResultReceiver receiver) {
        Intent intent = new Intent(ArtworkDisplaySettings.ACTION_REQUEST_STATUS);
        intent.setPackage(SYSTEM_UI_PACKAGE);
        intent.addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY | Intent.FLAG_RECEIVER_FOREGROUND);
        if (receiver != null) {
            intent.putExtra(ArtworkDisplaySettings.EXTRA_RESULT_RECEIVER, receiver);
        }
        return intent;
    }

    static void dispatchBroadcast(Context context, Intent intent) {
        // SystemUI's registerReceiver already enforces the sender permission; passing a
        // receiverPermission here would require SystemUI itself to hold our signature permission.
        context.sendBroadcast(intent);
    }

    static ArtworkDisplaySettings ensureBuiltInIdentity(Context context, ArtworkDisplaySettings settings) {
        String pkg = context.getPackageName();
        String expectedComponent = ArtworkDisplaySettings.builtInComponentName(pkg);
        String signer = settings.signer();
        try {
            String liveSigner = ArtworkSigningIdentity.read(context.getPackageManager(), pkg);
            if (!liveSigner.isEmpty()) signer = liveSigner;
        } catch (Exception ignored) { /* keep existing signer in JVM tests */ }
        if (expectedComponent.equals(settings.component()) && signer.equals(settings.signer())) {
            return settings;
        }
        if (signer.isEmpty()) return settings;
        return settings.withSelection(expectedComponent, signer);
    }
}
