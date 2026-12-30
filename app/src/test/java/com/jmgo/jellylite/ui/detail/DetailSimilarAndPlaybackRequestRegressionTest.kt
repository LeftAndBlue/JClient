package com.jmgo.jellylite.ui.detail

import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.player.engine.ExternalSubtitle
import com.jmgo.jellylite.player.engine.PlaybackRequest
import com.jmgo.jellylite.ui.common.PosterCardStyle
import com.jmgo.jellylite.ui.home.HomeImageResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 回归测试：详情页类似推荐横卡图源解析、货架卡片模式区分与外挂字幕默认预选请求参数。
 */
class DetailSimilarAndPlaybackRequestRegressionTest {

    @Test
    fun similarItemLandscapeImagePrefersThumbThenBackdropThenPrimary() {
        val server = "http://nas.local:8096"
        val withThumb = BaseItemDto(
            id = "s1",
            type = "Series",
            imageTags = mapOf("Thumb" to "t1", "Primary" to "p1"),
            backdropImageTags = listOf("b1")
        )
        assertTrue(
            HomeImageResolver.resolveLandscapeImageUrl(server, withThumb)
                .orEmpty()
                .contains("/Items/s1/Images/Thumb")
        )

        val withBackdrop = BaseItemDto(
            id = "s2",
            type = "Series",
            imageTags = mapOf("Primary" to "p2"),
            backdropImageTags = listOf("b2")
        )
        assertTrue(
            HomeImageResolver.resolveLandscapeImageUrl(server, withBackdrop)
                .orEmpty()
                .contains("/Items/s2/Images/Backdrop/0")
        )

        val primaryOnly = BaseItemDto(
            id = "s3",
            type = "Series",
            imageTags = mapOf("Primary" to "p3")
        )
        assertTrue(
            HomeImageResolver.resolveLandscapeImageUrl(server, primaryOnly)
                .orEmpty()
                .contains("/Items/s3/Images/Primary")
        )

        assertNotEquals(PosterCardStyle.LANDSCAPE_SHELF, PosterCardStyle.LANDSCAPE_GRID)
    }

    @Test
    fun playbackRequestPreservesDefaultSubtitlePreselectionAndInitialDisableFlag() {
        val subEn = ExternalSubtitle(url = "http://nas/sub/1.vtt", lang = "eng", isDefault = false)
        val subZh = ExternalSubtitle(url = "http://nas/sub/2.vtt", lang = "chi", isDefault = true)
        val req = PlaybackRequest(
            url = "http://nas/video/master.m3u8",
            externalSubtitles = listOf(subEn, subZh),
            initialSubtitleDisabled = false
        )
        assertEquals(1, req.externalSubtitles.count { it.isDefault })
        assertTrue(req.externalSubtitles.first { it.isDefault }.lang == "chi")
        assertFalse(req.initialSubtitleDisabled)

        val burnInReq = req.copy(initialSubtitleDisabled = true)
        assertTrue(burnInReq.initialSubtitleDisabled)
    }
}
