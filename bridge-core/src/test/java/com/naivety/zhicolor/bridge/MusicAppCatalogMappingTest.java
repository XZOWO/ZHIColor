package com.naivety.zhicolor.bridge;

import android.content.SharedPreferences;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.*;

public final class MusicAppCatalogMappingTest {
    @Test
    public void knownProviderPackagesIncludeBothPrimaryAndLegacyModules() {
        assertTrue(MusicAppCatalog.knownProviderPackages().contains("com.naivety.lyricon.amprovider"));
        assertTrue(MusicAppCatalog.knownProviderPackages().contains("io.github.proify.lyricon.amprovider"));
        assertTrue(MusicAppCatalog.knownProviderPackages().contains("com.naivety.lyricon.qishuiprovider"));
        assertTrue(MusicAppCatalog.knownProviderPackages().contains("com.naivety.lyricon.feiniuprovider"));
        assertTrue(MusicAppCatalog.knownProviderPackages().contains("com.naivety.lyricon.cloudprovider"));
        assertTrue(MusicAppCatalog.knownProviderPackages().contains("com.naivety.lyricon.meizuprovider"));
        assertTrue(MusicAppCatalog.knownProviderPackages().contains("com.naivety.lyricon.carprovider"));
        assertTrue(MusicAppCatalog.knownProviderPackages().contains("io.github.proify.lyricon.saltprovider"));
    }

    @Test
    public void clearProviderBindingRemovesOnlyMatchingProviderKeys() {
        PreferenceTestContext context = new PreferenceTestContext();
        BridgeSettings.initialize(context);
        SharedPreferences controls = BridgeSettings.controls(context);
        controls.edit()
                .putString("provider.com.example.one", "com.example.provider.a")
                .putString("provider.com.example.two", "com.example.provider.b")
                .apply();

        assertTrue(BridgeSettings.removeProviderBindings(context, "com.example.provider.a"));
        assertFalse(BridgeSettings.removeProviderBindings(context, "com.example.provider.missing"));

        Map<String, ?> after = context.values(BridgeSettings.CONTROL_PREFS);
        assertFalse(after.containsKey("provider.com.example.one"));
        assertEquals("com.example.provider.b", after.get("provider.com.example.two"));
    }
}
