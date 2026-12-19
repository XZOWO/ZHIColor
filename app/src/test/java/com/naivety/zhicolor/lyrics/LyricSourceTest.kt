package com.naivety.zhicolor.lyrics
import io.github.proify.lyricon.lyric.model.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class LyricSourceTest {
 @Test fun sourceRoutesAreOnlyLyriconEcosystem(){assertEquals(LyricSourceMode.OFF,LyricSourceMode.choose(false,true));assertEquals(LyricSourceMode.OFFICIAL,LyricSourceMode.choose(true,true));assertEquals(LyricSourceMode.DIRECT_PROVIDER,LyricSourceMode.choose(true,false))}
 @Test fun enhancedLyricsKeepAbsoluteWordTimesAndTranslations(){
  val song=Song(id="1",name="Song",artist="Artist",lyrics=listOf(RichLyricLine(begin=1000,end=2000,text="hello",words=listOf(LyricWord(begin=1100,end=1800,text="hello")),translation="你好")))
  val json=JSONObject(LyriconPayloadEncoder.encode(song,"com.example.music")!!)
  assertEquals("lyricon",json.getString("provider"));assertTrue(json.getString("rawLyric").contains("<00:01.100>hello<00:01.800>"));assertTrue(json.getString("translationLyric").contains("[00:01.000]你好"))
 }
 @Test fun sameTitleDifferentArtistIsNotTheSameTrack(){assertFalse(LyriconPayloadEncoder.matches(Song(name="Song",artist="A"),"Song","B"))}
 @Test fun qqTitleInArtistMetadataCanMatch(){assertTrue(LyriconPayloadEncoder.matches(Song(name="Song",artist="Artist"),"current lyric","Song - Artist"))}
 @Test fun textOnlyProviderUsesEventRowsNotAudioProgress(){val window=LyricTextWindow();for(i in 0..6)window.accept("line$i","track");val json=JSONObject(window.encode("Song","Artist","track")!!);assertEquals("sentence-window-v1",json.getString("displayMode"));assertEquals(4,json.getInt("currentLine"));assertEquals(5,json.getString("lyric").lines().size);assertFalse(json.has("position"));window.clear();assertFalse(window.available("track"))}
 @Test fun emptyLyricsDoNotInventPayload(){assertNull(LyriconPayloadEncoder.encode(Song(name="Song"),"com.example.music"))}
 @Test fun lyricTextWindowAcceptReturnsTrueOnlyOnMeaningfulContentChanges(){
  val window=LyricTextWindow()
  assertFalse(window.accept("   ","trackA"))
  assertFalse(window.accept("hello",""))
  assertTrue(window.accept("first line","trackA"))
  assertFalse(window.accept("first line","trackA"))
  assertTrue(window.accept("first line\n第一句","trackA"))
  assertFalse(window.accept("first line\n第一句","trackA"))
  assertTrue(window.accept("","trackA"))
  assertFalse(window.accept("","trackA"))
  assertTrue(window.accept("second track","trackA"))
  assertTrue(window.accept("   ","trackB"))
  assertFalse(window.accept("   ","trackB"))
  assertTrue(window.accept("track B line","trackB"))
  assertTrue(window.accept("track C line","trackC"))
 }
 @Test fun payloadEncoderMatchesCacheStaysConsistentAcrossRepeatedQueries(){
  val contaminatedSong=Song(
   id="ncm:64638",
   name="作词: 何启弘",
   artist="圣诞结 - 陈奕迅",
   duration=285_000L,
   lyrics=listOf(
    RichLyricLine(begin=1_000L,end=4_000L,text="作词 : 何启弘"),
    RichLyricLine(begin=5_000L,end=8_000L,text="心碎的像街上的纸屑",translation="Broken like paper scraps on the street"),
   ),
  )
  val liveLyricSong=Song(
   id="100",
   name="悬崖",
   artist="歌手甲",
   lyrics=listOf(
    RichLyricLine(begin=1_000L,end=4_000L,text="就算生活把我推向孤单的悬崖",translation="Even if life pushes me off the cliff"),
    RichLyricLine(begin=4_500L,end=6_000L,text="short",translation="短句"),
   ),
  )
  repeat(3) {
   assertTrue(LyriconPayloadEncoder.matches(
    contaminatedSong,"圣诞结","陈奕迅",null,"64638",285_000L))
   assertTrue(LyriconPayloadEncoder.isContaminatedSongMatchingTrack(
    contaminatedSong,"圣诞结","陈奕迅","64638",285_000L))
   assertFalse(LyriconPayloadEncoder.isContaminatedSongMatchingTrack(
    contaminatedSong,"浮夸","陈奕迅","99999",180_000L))
   assertTrue(LyriconPayloadEncoder.matches(
    liveLyricSong,"就算生活把我推向孤","悬崖",null,null,0L))
   assertTrue(LyriconPayloadEncoder.matches(
    liveLyricSong,"就算生活把我推向孤单的悬崖","悬崖",null,null,0L))
   assertFalse(LyriconPayloadEncoder.matches(
    liveLyricSong,"Love","歌手甲",null,null,0L))
  }
 }
}
