package com.ksaetone.app

import org.junit.Assert.assertEquals
import org.junit.Test

class AppLanguageTest {
    @Test
    fun parsesLanguageTagsIncludingRegionVariants() {
        assertEquals(AppLanguage.English, AppLanguage.fromTag("en"))
        assertEquals(AppLanguage.English, AppLanguage.fromTag("en-US"))
        assertEquals(AppLanguage.Khmer, AppLanguage.fromTag("km"))
        assertEquals(AppLanguage.Khmer, AppLanguage.fromTag("km-KH"))
        assertEquals(AppLanguage.Khmer, AppLanguage.fromTag("km_KH"))
        assertEquals(AppLanguage.System, AppLanguage.fromTag("fr"))
        assertEquals(AppLanguage.System, AppLanguage.fromTag(""))
        assertEquals(AppLanguage.System, AppLanguage.fromTag(null))
    }

    @Test
    fun parsesSavedPreferenceNamesWithSystemFallback() {
        assertEquals(AppLanguage.English, AppLanguage.fromSavedName("English"))
        assertEquals(AppLanguage.Khmer, AppLanguage.fromSavedName("Khmer"))
        assertEquals(AppLanguage.System, AppLanguage.fromSavedName("System"))
        assertEquals(AppLanguage.System, AppLanguage.fromSavedName("unknown"))
        assertEquals(AppLanguage.System, AppLanguage.fromSavedName(null))
    }
}
