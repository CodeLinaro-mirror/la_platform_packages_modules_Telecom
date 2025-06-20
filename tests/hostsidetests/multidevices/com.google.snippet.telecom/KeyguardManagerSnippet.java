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

import android.app.KeyguardManager;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import com.google.android.mobly.snippet.Snippet;
import com.google.android.mobly.snippet.rpc.Rpc;

/** Snippet class for KeyguardManager APIs. */
public class KeyguardManagerSnippet implements Snippet {

  private final Context context;
  private final KeyguardManager keyguardManager;

  public KeyguardManagerSnippet() {
    context = InstrumentationRegistry.getInstrumentation().getContext();
    keyguardManager = context.getSystemService(KeyguardManager.class);
  }

  @Rpc(description = "Returns true if the device is locked, false otherwise.")
  public boolean keyguardIsDeviceLocked() {
    return keyguardManager.isDeviceLocked();
  }

  @Override
  public void shutdown() {}
}
