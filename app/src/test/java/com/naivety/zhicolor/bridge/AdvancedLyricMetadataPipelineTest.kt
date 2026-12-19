package com.naivety.zhicolor.bridge

import com.naivety.zhicolor.lyrics.LyriconPayloadEncoder
import com.naivety.zhicolor.bridge.LyricAuxiliaryTextPolicy
import io.github.proify.lyricon.lyric.model.*
import org.junit.Assert.*
import org.junit.Test

class AdvancedLyricMetadataPipelineTest {
    private fun assembled(vararg lines: RichLyricLine): com.naivety.zhicolor.bridge.render.WordLyricModel {
        val encoded = LyriconPayloadEncoder.encode(Song(name="Song", lyrics=lines.toList()), "com.apple.android.music")!!
        val payload = LyricInfoContract.parse(encoded)!!
        val sink = object: LyricParseTraceSink {
            override fun traceEnabled() = false
            override fun trace(message: String) {}
            override fun onCoreParseFailure(primarySource: Boolean, failure: Throwable) {}
        }
        return NativeLyricModelAssembler(sink).assemble(payload.rawLyric, true, payload.lyric, true,
            payload.translationLyric, payload.lineMetadata).model
    }

    @Test fun translationAndRomanizationSurviveTogetherWithoutChangingStandardTranslation() {
        val model = assembled(RichLyricLine(begin=1000, end=4000, text="原文", translation="译文", roma="yuan wen"))
        val line = model.lines.single()
        assertEquals(1, model.translationCount())
        assertEquals(1, model.romanizationCount())
        assertEquals("译文", line.translation)
        assertEquals("译文", LyricAuxiliaryTextPolicy.translation(line))
        assertEquals("yuan wen", line.romanization)
        assertNull(line.romanizationLine)
    }
    @Test fun romanizationOnlyNeverCreatesATranslationOrATranslationClock() {
        val source = RichLyricLine(begin=1000, end=4000, text="原文", roma="yuan wen")
        val encoded = LyriconPayloadEncoder.encode(Song(name="Song", lyrics=listOf(source)), "com.netease.cloudmusic")!!
        assertEquals("", LyricInfoContract.parse(encoded)!!.translationLyric)
        val model = assembled(source)
        val line = model.lines.single()
        assertEquals(0, model.translationCount())
        assertEquals(1, model.romanizationCount())
        assertEquals("", line.translation)
        assertEquals("", LyricAuxiliaryTextPolicy.translation(line))
        assertNull(line.translationLine)
        assertEquals("yuan wen", line.romanization)
    }
    @Test fun genuineTranslationWordsAreKeptWhenOnlyTheTokensSupplyTranslatedText() {
        val model = assembled(RichLyricLine(begin=1000, end=5000, text="こんにちは", roma="konnichiwa",
            translationWords=listOf(LyricWord(begin=1400, end=1750, text="你"),
                LyricWord(begin=1800, end=2050, text="好"))))
        val line = model.lines.single()
        assertEquals("你好", line.translation)
        assertEquals("konnichiwa", line.romanization)
        assertEquals(1400L, line.translationLine!!.firstProgressStartMillis())
        assertNull(line.romanizationLine)
    }

    @Test fun backgroundOnlyAuxiliaryTextCountsForTheWholeSong() {
        val model = assembled(RichLyricLine(begin=1000, end=4000, text="lead", secondary="echo",
            metadata=LyricMetadata(mapOf("secondaryRomanization" to "eko", "secondaryTranslation" to "回声"))))
        val line = model.lines.single()
        assertEquals("", line.romanization)
        assertEquals("", line.translation)
        assertEquals("eko", line.secondaryLine!!.romanization)
        assertEquals("回声", line.secondaryLine!!.translation)
        assertEquals(1, model.translationCount())
        assertEquals(1, model.romanizationCount())
    }
    @Test fun sameTimeRowsKeepIndependentIdsAndExplicitBackgroundParent() {
        val model = assembled(
            RichLyricLine(begin=1000, end=4000, text="lead", secondary="echo",
                metadata=LyricMetadata(mapOf("backgroundPosition" to "top"))),
            RichLyricLine(begin=1000, end=5000, text="other"))
        assertEquals(2, model.lines.size)
        val first = model.lines[0]
        assertNotEquals(first.lineId, model.lines[1].lineId)
        assertEquals("unknown", first.sourceRole)
        assertEquals("background", first.secondaryLine!!.sourceRole)
        assertEquals(first.lineId, first.secondaryLine!!.parentLineId)
        assertEquals("top", first.secondaryLine!!.backgroundPosition)
    }
}
