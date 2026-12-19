package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class TvLiveRefreshTest {
    private val id = "0123456789abcdef0123456789abcdef"
    private val old = TvChannel(id,"Россия 24","ТВ",null,"https://bl.rutube.ru/live.m3u8?expire=1")
    private val valid = "https://bl.rutube.ru/fresh.m3u8"
    private fun response(url: String = valid, flags: String = "") =
        """{"video_id":"$id",$flags"video_balancer":{"m3u8":"$url"}}"""

    @Test fun onlyAcceptFreshPublicOptionsForTheSameChannel() {
        assertEquals(old.copy(streamUrl = valid),tvPublishedLive(old,response()))
        for (link in listOf(old.streamUrl,"https://bl.rutube.ru/fresh.m3u8?expire=1",
            "https://other.example.org/channel.m3u8","http://bl.rutube.ru/stream.m3u8"))
            assertNull(tvPublishedLive(old,response(link)))
        assertNull(tvPublishedLive(old,response().replace(id,"other")))
        for (flags in listOf(""""is_live":false,""" , """"is_paid":true,""" ,
            """"is_hidden":true,""" , """"is_drm":true,""" , """"acl_access":{"is_forbidden":true},""" ))
            assertNull(tvPublishedLive(old,response(flags = flags)))
    }
}
