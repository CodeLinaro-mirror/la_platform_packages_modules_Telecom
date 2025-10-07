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

import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;
import android.telecom.Connection;
import android.telecom.ConnectionRequest;
import android.telecom.ConnectionService;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import com.google.android.mobly.snippet.util.Log;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** ConnectionService implementation for Mobly Snippet. */
public class ManagedConnectionService extends ConnectionService {
  static final int TIMEOUT_MILLIS = 10_000;

  final Object mConnectionsLock = new Object();

  private List<ConnectionImpl> mConnections = new ArrayList<>();
  private CountDownLatch mConnectionLatch = new CountDownLatch(1);

  private ConnectionImpl.Listener mConnectionListener =
      new ConnectionImpl.Listener() {
        @Override
        void onDestroyed(ConnectionImpl connection) {
          Log.i("onDestroyed: " + connection);
          synchronized (mConnectionsLock) {
            mConnections.remove(connection);
          }
        }
      };

  private static ManagedConnectionService mConnectionService;
  private static CountDownLatch mBindingLatch = new CountDownLatch(1);

  public static ManagedConnectionService getConnectionService() {
    return mConnectionService;
  }

  public static ManagedConnectionService waitForAndGetConnectionService() {
    if (mConnectionService == null) {
      try {
        mBindingLatch.await(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
      } catch (InterruptedException e) {
        Log.w("waiting for connection service is interrupted");
      }
    }
    return mConnectionService;
  }

  public List<ConnectionImpl> getConnections() {
    synchronized (mConnectionsLock) {
      return new ArrayList<ConnectionImpl>(mConnections);
    }
  }

  public ConnectionImpl waitForAndGetConnection() {
    try {
      mConnectionLatch.await(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
    } catch (InterruptedException e) {
      Log.w("waiting for connection service is interrupted");
    }
    mConnectionLatch = new CountDownLatch(1);
    synchronized (mConnectionsLock) {
      if (mConnections.size() > 0) {
        return mConnections.get(0);
      } else {
        return null;
      }
    }
  }

  public void onBindClient(Intent intent) {
    mConnectionService = this;
    if (mBindingLatch != null) {
      mBindingLatch.countDown();
    }
    mBindingLatch = new CountDownLatch(1);
  }

  @Override
  public boolean onUnbind(Intent intent) {
    Log.i("onUnbind: " + intent);
    mConnectionService = null;
    return super.onUnbind(intent);
  }

  @Override
  public Connection onCreateOutgoingConnection(
      PhoneAccountHandle connectionManagerAccount, final ConnectionRequest request) {
    Log.i("onCreateOutgoingConnection: " + connectionManagerAccount + ", " + request);
    return createManagedConnection(request, false);
  }

  @Override
  public Connection onCreateIncomingConnection(
      PhoneAccountHandle connectionManagerPhoneAccount, ConnectionRequest request) {
    Log.i("onCreateIncomingConnection: " + connectionManagerPhoneAccount + ", " + request);
    return createManagedConnection(request, true);
  }

  @Override
  public void onCreateIncomingConnectionFailed(
      PhoneAccountHandle connectionManagerHandle, ConnectionRequest request) {
    Log.i("onCreateIncomingConnectionFailed: " + connectionManagerHandle + ", " + request);
  }

  @Override
  public void onCreateOutgoingConnectionFailed(
      PhoneAccountHandle connectionManagerHandle, ConnectionRequest request) {
    Log.i("onCreateOutgoingConnectionFailed: " + connectionManagerHandle + ", " + request);
  }

  private Connection createManagedConnection(ConnectionRequest request, boolean isIncoming) {
    boolean useAudioClip =
        request.getExtras().getBoolean(ConnectionImpl.EXTRA_PLAY_CS_AUDIO, false);
    ConnectionImpl connection =
        new ConnectionImpl(getApplicationContext(), isIncoming, mConnectionListener, useAudioClip);
    connection.setAudioModeIsVoip(true);
    connection.setConnectionCapabilities(
        Connection.CAPABILITY_SUPPORT_HOLD | Connection.CAPABILITY_HOLD);
    connection.setAddress(request.getAddress(), TelecomManager.PRESENTATION_ALLOWED);
    connection.setExtras(request.getExtras());

    Bundle moreExtras = new Bundle();
    moreExtras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, request.getAccountHandle());
    connection.putExtras(moreExtras);
    connection.setVideoState(request.getVideoState());

    synchronized (mConnectionsLock) {
      mConnections.add(connection);
    }
    if (mConnectionLatch != null) {
      mConnectionLatch.countDown();
    }
    return connection;
  }
}

