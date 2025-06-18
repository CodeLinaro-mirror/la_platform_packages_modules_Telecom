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
import android.os.PowerManager;
import androidx.test.platform.app.InstrumentationRegistry;
import com.google.android.mobly.snippet.Snippet;
import com.google.android.mobly.snippet.rpc.Rpc;

/** Snippet class for PowerManager APIs. */
public class PowerManagerSnippet implements Snippet {

  private final Context context;
  private final PowerManager powerManager;

  public PowerManagerSnippet() {
    context = InstrumentationRegistry.getInstrumentation().getContext();
    powerManager = context.getSystemService(PowerManager.class);
  }

  @Rpc(description = "Returns true if the device is in interactive mode, false otherwise.")
  public boolean powerIsInteractive() {
    return powerManager.isInteractive();
  }

  @Override
  public void shutdown() {}
}
