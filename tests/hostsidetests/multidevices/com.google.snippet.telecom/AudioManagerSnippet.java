/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.google.snippet.telecom;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.telecom.TelecomManager;
import androidx.test.platform.app.InstrumentationRegistry;
import com.google.android.mobly.snippet.Snippet;
import com.google.android.mobly.snippet.rpc.Rpc;
import com.google.android.mobly.snippet.util.Log;

/** Snippet class for AudioManager APIs. */
public class AudioManagerSnippet implements Snippet {

  private static final Context context = InstrumentationRegistry.getInstrumentation().getContext();

  private final TelecomManager telecomManager;
  private final AudioManager audioManager;

  private MediaPlayer mediaPlayer = null;

  public AudioManagerSnippet() {
    telecomManager = context.getSystemService(TelecomManager.class);
    audioManager = context.getSystemService(AudioManager.class);
  }

  // TODO: b/435298565 - Add different audio files for multiple calls.
  @Rpc(description = "Plays the call audio.")
  public void startCallAudio() {
    if (!telecomManager.isInCall()) {
      throw new IllegalStateException(
          "Cannot start call audio when there is no active call.");
    }

    if (mediaPlayer != null) {
      throw new IllegalStateException(
          "Cannot start another call audio, MediaPlayer has been initialized.");
    }

    mediaPlayer = createMediaPlayerForVoip();
    mediaPlayer.start();
  }

  @Rpc(description = "Stops the call audio.")
  public void stopCallAudio() {
    if (mediaPlayer == null) {
      Log.d("MediaPlayer is not initialized, skip stopping the call audio.");
      return;
    }

    mediaPlayer.stop();
    mediaPlayer.release();
    mediaPlayer = null;
  }

  @Rpc(description = "Sets the ringer mode.")
  public void setRingerMode(int mode) {
    audioManager.setRingerMode(mode);
  }

  @Rpc(description = "Sets the ring volume.")
  public void setRingVolume(int volume) {
    audioManager.setStreamVolume(AudioManager.STREAM_RING, volume, AudioManager.FLAG_SHOW_UI);
  }

  @Rpc(description = "Gets the maximum ring volume.")
  public int getMaxRingVolume() {
    return audioManager.getStreamMaxVolume(AudioManager.STREAM_RING);
  }

  @Rpc(description = "Gets the current ring volume.")
  public int getRingVolume() {
    return audioManager.getStreamVolume(AudioManager.STREAM_RING);
  }

  @Rpc(description = "Gets the current ringer mode.")
  public int getRingerMode() {
    return audioManager.getRingerMode();
  }

  @Rpc(description = "Sets the voice call volume.")
  public void setVoiceCallVolume(int volume) {
    audioManager.setStreamVolume(AudioManager.STREAM_VOICE_CALL, volume, 0);
  }

  @Rpc(description = "Gets the maximum voice call volume.")
  public int getMaxVoiceCallVolume() {
    return audioManager.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL);
  }

  @Rpc(description = "Gets the current voice call volume.")
  public int getVoiceCallVolume() {
    return audioManager.getStreamVolume(AudioManager.STREAM_VOICE_CALL);
  }

  public static MediaPlayer createMediaPlayerForVoip() {
    AudioAttributes voiceCallAttributes =
        new AudioAttributes.Builder()
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .build();
    int audioSessionId = context.getSystemService(AudioManager.class).generateAudioSessionId();
    MediaPlayer mediaPlayer =
        MediaPlayer.create(
            context, R.raw.telecom_test_call_audio, voiceCallAttributes, audioSessionId);
    mediaPlayer.setLooping(true);
    return mediaPlayer;
  }

  @Override
  public void shutdown() {
    stopCallAudio();
  }
}
