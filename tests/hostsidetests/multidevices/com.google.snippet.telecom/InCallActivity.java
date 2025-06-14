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

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;

/**
 * Activity for InCallService.
 *
 * <p>Suppressing deprecation for LocalBroadcastManager since this usage is retained due to legacy
 * project constraints. Will consider migrating to AndroidX and replacing to {@link
 * androidx.lifecycle.LiveData} when feasible.
 */
@SuppressWarnings("deprecation")
public class InCallActivity extends Activity {

  public static final String ACTION_FINISH_INCALLACTIVITY = "ACTION_FINISH_INCALLACTIVITY";

  private BroadcastReceiver broadcastReceiver;

  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    setContentView(R.layout.activity_call_screen);
    setShowWhenLocked(true);
    setTurnScreenOn(true);

    broadcastReceiver =
        new BroadcastReceiver() {
          @Override
          public void onReceive(Context context, Intent intent) {
            if (intent.getAction().equals(ACTION_FINISH_INCALLACTIVITY)) {
              finish();
            }
          }
        };
    LocalBroadcastManager.getInstance(this)
        .registerReceiver(broadcastReceiver, new IntentFilter(ACTION_FINISH_INCALLACTIVITY));
  }

  @Override
  protected void onDestroy() {
    super.onDestroy();
    LocalBroadcastManager.getInstance(this).unregisterReceiver(broadcastReceiver);
  }
}

