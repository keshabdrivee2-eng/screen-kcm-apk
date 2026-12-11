package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.media.VideoEncoderTrack
import com.example.model.RecordingConfig
import com.example.ui.util.formatCountdownMs
import com.example.ui.util.formatFileSize
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("FrameCast", appName)
  }

  @Test
  fun `default recording config uses 30 fps and 30 minute timer`() {
    val config = RecordingConfig()
    assertEquals(30, config.durationMinutes)
    assertEquals(30, config.targetFps)
    assertEquals(1_800_000L, config.durationMs)
    assertEquals("30:00", formatCountdownMs(config.durationMs))
  }

  @Test
  fun `video encoder aligns dimensions to multiple of 16`() {
    assertEquals(720, VideoEncoderTrack.alignTo16(720))
    assertEquals(1072, VideoEncoderTrack.alignTo16(1080))
    assertEquals("2.0 MB", formatFileSize(2L * 1024L * 1024L))
  }
}
