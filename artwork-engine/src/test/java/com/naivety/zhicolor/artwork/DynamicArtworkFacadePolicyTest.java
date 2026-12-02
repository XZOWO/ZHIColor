package com.naivety.zhicolor.artwork;

import org.junit.Test;
import static org.junit.Assert.*;

public class DynamicArtworkFacadePolicyTest {
    @Test
    public void countryCodeNormalizationAcceptsTwoLettersOnly() {
        assertEquals("us", DynamicArtworkFacade.normalizeCountryCode(" US "));
        assertEquals("cn", DynamicArtworkFacade.normalizeCountryCode("cn"));
        assertNull(DynamicArtworkFacade.normalizeCountryCode("usa"));
        assertNull(DynamicArtworkFacade.normalizeCountryCode("1a"));
        assertNull(DynamicArtworkFacade.normalizeCountryCode(""));
        assertNull(DynamicArtworkFacade.normalizeCountryCode(null));
    }

    @Test
    public void cacheLimitValidationAndClampingEnforceBounds() {
        assertEquals(DynamicArtworkFacade.MIN_CACHE_LIMIT_MB, DynamicArtworkFacade.clampCacheLimitMb(10));
        assertEquals(DynamicArtworkFacade.MAX_CACHE_LIMIT_MB, DynamicArtworkFacade.clampCacheLimitMb(50_000));
        assertEquals(512, DynamicArtworkFacade.clampCacheLimitMb(512));
        assertFalse(DynamicArtworkFacade.isValidCacheLimitMb(32));
        assertTrue(DynamicArtworkFacade.isValidCacheLimitMb(64));
        assertTrue(DynamicArtworkFacade.isValidCacheLimitMb(8000));
        assertFalse(DynamicArtworkFacade.isValidCacheLimitMb(8001));
    }

    @Test
    public void matchLevelNormalizationFallsBackToStandard() {
        assertEquals("strict", DynamicArtworkFacade.normalizeMatchLevel("strict"));
        assertEquals("loose", DynamicArtworkFacade.normalizeMatchLevel("loose"));
        assertEquals("standard", DynamicArtworkFacade.normalizeMatchLevel("standard"));
        assertEquals("standard", DynamicArtworkFacade.normalizeMatchLevel("invalid"));
        assertEquals("standard", DynamicArtworkFacade.normalizeMatchLevel(null));
    }
}
