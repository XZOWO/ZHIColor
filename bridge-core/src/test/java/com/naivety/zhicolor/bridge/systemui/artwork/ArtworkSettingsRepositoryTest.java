package com.naivety.zhicolor.bridge.systemui.artwork;

import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

public class ArtworkSettingsRepositoryTest {
    private static final String SIGNER = "a".repeat(64);
    private static final String COMPONENT = "com.naivety.zhicolor/com.naivety.zhicolor.artwork.DynamicArtworkService";

    private static final class RecordingContext extends ContextWrapper {
        final Map<String, Map<String, Object>> domains = new LinkedHashMap<>();
        final List<Intent> unprotectedBroadcasts = new ArrayList<>();
        final List<String> protectedBroadcastPermissions = new ArrayList<>();

        RecordingContext() {
            super(null);
        }

        @Override
        public String getPackageName() {
            return "com.naivety.zhicolor";
        }

        @Override
        public SharedPreferences getSharedPreferences(String name, int mode) {
            Map<String, Object> values = domains.computeIfAbsent(name, ignored -> new LinkedHashMap<>());
            return (SharedPreferences) Proxy.newProxyInstance(
                    SharedPreferences.class.getClassLoader(),
                    new Class<?>[] {SharedPreferences.class},
                    (proxy, method, args) -> {
                        String op = method.getName();
                        if ("getAll".equals(op)) return new LinkedHashMap<>(values);
                        if ("contains".equals(op)) return values.containsKey(args[0]);
                        if ("edit".equals(op)) return editor(values);
                        if (op.startsWith("get")) return values.getOrDefault(args[0], args[1]);
                        return null;
                    });
        }

        private SharedPreferences.Editor editor(Map<String, Object> values) {
            Map<String, Object> pending = new LinkedHashMap<>();
            Set<String> removed = new LinkedHashSet<>();
            boolean[] clear = {false};
            return (SharedPreferences.Editor) Proxy.newProxyInstance(
                    SharedPreferences.Editor.class.getClassLoader(),
                    new Class<?>[] {SharedPreferences.Editor.class},
                    (proxy, method, args) -> {
                        String op = method.getName();
                        if (op.startsWith("put")) {
                            Object val = args[1] instanceof Set ? new LinkedHashSet<>((Set<?>) args[1]) : args[1];
                            pending.put((String) args[0], val);
                            removed.remove(args[0]);
                        } else if ("remove".equals(op)) {
                            pending.remove(args[0]);
                            removed.add((String) args[0]);
                        } else if ("clear".equals(op)) {
                            clear[0] = true;
                        } else if ("apply".equals(op) || "commit".equals(op)) {
                            if (clear[0]) values.clear();
                            for (String key : removed) values.remove(key);
                            values.putAll(pending);
                            return "commit".equals(op) ? true : null;
                        }
                        return proxy;
                    });
        }

        @Override
        public void sendBroadcast(Intent intent) {
            unprotectedBroadcasts.add(intent);
        }

        @Override
        public void sendBroadcast(Intent intent, String receiverPermission) {
            protectedBroadcastPermissions.add(receiverPermission);
            throw new AssertionError("SystemUI broadcasts must not set receiverPermission: " + receiverPermission);
        }
    }

    @Test
    public void saveAndBroadcastDispatchesWithoutReceiverPermissionAndIncrementsRevision() {
        RecordingContext context = new RecordingContext();
        ArtworkDisplaySettings candidate = ArtworkDisplaySettings.defaults()
                .withSelection(COMPONENT, SIGNER)
                .withEnabled(true);

        ArtworkDisplaySettings saved = ArtworkSettingsRepository.saveAndBroadcast(context, candidate);

        assertEquals(1L, saved.revision());
        assertTrue(saved.active());
        assertEquals(COMPONENT, saved.component());
        assertEquals(SIGNER, saved.signer());
        assertEquals(1, context.unprotectedBroadcasts.size());
        assertNotNull(context.unprotectedBroadcasts.get(0));
        assertTrue(context.protectedBroadcastPermissions.isEmpty());

        ArtworkDisplaySettings reloaded = ArtworkSettingsRepository.load(context);
        assertEquals(saved, reloaded);
    }

    @Test
    public void broadcastCurrentAndStatusDispatchNeverUseReceiverPermission() {
        RecordingContext context = new RecordingContext();
        ArtworkDisplaySettings current = ArtworkDisplaySettings.defaults()
                .withSelection(COMPONENT, SIGNER)
                .withEnabled(true)
                .withRevision(5);

        ArtworkSettingsRepository.broadcastCurrent(context, current);
        ArtworkSettingsRepository.dispatchBroadcast(context, ArtworkSettingsRepository.buildStatusRequestIntent(null));

        assertEquals(2, context.unprotectedBroadcasts.size());
        assertTrue(context.protectedBroadcastPermissions.isEmpty());
    }
}
