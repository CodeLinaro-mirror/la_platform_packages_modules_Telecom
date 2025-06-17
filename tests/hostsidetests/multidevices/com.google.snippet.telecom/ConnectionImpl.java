/*
 * Copyright (C) 2025 The Android Open Source Project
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
import android.telecom.CallAudioState;
import android.telecom.Connection;
import android.telecom.DisconnectCause;
import android.telecom.VideoProfile;
import android.util.ArraySet;
import com.google.android.mobly.snippet.util.Log;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Connection implementation for Mobly Snippet. */
public class ConnectionImpl extends Connection {

  /** Listener used to inform the Telecom Mobly Snippet of changes to a connection. */
  public abstract static class Listener {
    void onDestroyed(ConnectionImpl connection) {}
    ;

    void onDisconnect(ConnectionImpl connection) {}
    ;

    void onHold(ConnectionImpl connection) {}
    ;

    void onUnhold(ConnectionImpl connection) {}
    ;

    void onAnswer(ConnectionImpl connection, int videoState) {}
    ;

    void onReject(ConnectionImpl connection) {}
    ;

    void onShowIncomingCallUi(ConnectionImpl connection) {}
    ;
  }

  public static final String EXTRA_PLAY_CS_AUDIO = "com.google.snippet.telecom.PLAY_CS_AUDIO";

  private final boolean isIncomingCall;
  private final Set<Listener> listeners = new ArraySet<>();
  private final MediaPlayer mediaPlayer;
  private final Context context;
  private CountDownLatch waitForCallAudioStateChanged = new CountDownLatch(1);

  public ConnectionImpl(
      Context context, boolean isIncomingCall, Listener listener, boolean hasAudio) {
    this.context = context;
    this.isIncomingCall = isIncomingCall;
    this.listeners.add(listener);
    if (hasAudio) {
      this.mediaPlayer = createMediaPlayer();
    } else {
      this.mediaPlayer = null;
    }
  }

  public boolean isIncomingCall() {
    return isIncomingCall;
  }

  public void addListener(Listener listener) {
    listeners.add(listener);
  }

  @Override
  public void onDisconnect() {
    setDisconnectedAndDestroy(new DisconnectCause(DisconnectCause.LOCAL));

    if (listeners != null) {
      listeners.forEach(l -> l.onDisconnect(ConnectionImpl.this));
    }
  }

  @Override
  public void onHold() {
    setOnHold();

    if (listeners != null) {
      listeners.forEach(l -> l.onHold(ConnectionImpl.this));
    }

    if (mediaPlayer != null && mediaPlayer.isPlaying()) {
      Log.d("onHold: pausing media player");
      mediaPlayer.pause();
    }
  }

  @Override
  public void onUnhold() {
    setActive();

    if (listeners != null) {
      listeners.forEach(l -> l.onUnhold(ConnectionImpl.this));
    }

    if (mediaPlayer != null) {
      mediaPlayer.start();
    }
  }

  @Override
  public void onAnswer(int videoState) {
    setVideoState(videoState);
    setActive();

    if (mediaPlayer != null && !mediaPlayer.isPlaying()) {
      Log.d("onAnswer: playing media");
      mediaPlayer.start();
    }

    if (listeners != null) {
      listeners.forEach(l -> l.onAnswer(ConnectionImpl.this, videoState));
    }
  }

  @Override
  public void onAnswer() {
    onAnswer(VideoProfile.STATE_AUDIO_ONLY);
  }

  @Override
  public void onReject() {
    setDisconnectedAndDestroy(new DisconnectCause(DisconnectCause.REJECTED));

    if (listeners != null) {
      listeners.forEach(l -> l.onReject(ConnectionImpl.this));
    }
  }

  @Override
  public void onShowIncomingCallUi() {
    if (listeners != null) {
      listeners.forEach(l -> l.onShowIncomingCallUi(ConnectionImpl.this));
    }
  }

  public void onCallAudioStateChanged(CallAudioState state) {
    waitForCallAudioStateChanged.countDown();
    waitForCallAudioStateChanged = new CountDownLatch(1);
  }

  public void waitForAudioStateChanged() {
    try {
      waitForCallAudioStateChanged.await(
          ManagedConnectionService.TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
    } catch (InterruptedException e) {
      Log.w("wating for audio state changed is interrupted");
    }
  }

  private void setDisconnectedAndDestroy(DisconnectCause cause) {
    setDisconnected(cause);
    destroy();

    if (mediaPlayer != null && mediaPlayer.isPlaying()) {
      mediaPlayer.stop();
    }

    if (listeners != null) {
      listeners.forEach(l -> l.onDestroyed(ConnectionImpl.this));
    }
  }

  private MediaPlayer createMediaPlayer() {
    AudioAttributes voiceCallAttributes =
        new AudioAttributes.Builder()
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .build();
    int audioSessionId = context.getSystemService(AudioManager.class).generateAudioSessionId();
    // Prepare the media player to play a tone when there is a call.
    MediaPlayer mediaPlayer =
        MediaPlayer.create(
            context, R.raw.telecom_test_call_audio, voiceCallAttributes, audioSessionId);
    mediaPlayer.setLooping(true);
    return mediaPlayer;
  }
}

