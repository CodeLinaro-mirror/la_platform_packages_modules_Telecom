/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.google.snippet.telecom;

import static com.google.common.base.Strings.isNullOrEmpty;
import static java.util.concurrent.TimeUnit.SECONDS;

import android.content.ComponentName;
import android.content.Context;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.OutcomeReceiver;
import android.telecom.Call;
import android.telecom.CallAttributes;
import android.telecom.CallControl;
import android.telecom.CallControlCallback;
import android.telecom.CallEndpoint;
import android.telecom.CallEventCallback;
import android.telecom.CallException;
import android.telecom.DisconnectCause;
import android.telecom.PhoneAccount;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;
import androidx.test.platform.app.InstrumentationRegistry;
import com.google.android.mobly.snippet.Snippet;
import com.google.android.mobly.snippet.event.EventCache;
import com.google.android.mobly.snippet.event.SnippetEvent;
import com.google.android.mobly.snippet.rpc.Rpc;
import com.google.android.mobly.snippet.rpc.RpcOptional;
import com.google.android.mobly.snippet.util.Log;
import com.google.errorprone.annotations.CanIgnoreReturnValue;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * A Mobly snippet that exposes Telecom APIs for transactional calls.
 */
public class TelecomTransactionalSnippet implements Snippet {
  private static final String SET_ACTIVE = "SET_ACTIVE";
  private static final String SET_INACTIVE = "SET_INACTIVE";
  private static final String ANSWER = "ANSWER";
  private static final String DISCONNECT = "DISCONNECT";

  private static final String CALL_DISPLAY_NAME = "Test Call";
  private static final String ACCOUNT_LABEL = "Transactional Account";
  private static final String EVENT_AVAILABLE_ENDPOINTS_CHANGED = "AvailableEndpointsChanged";
  private static final int MAX_RETRY_COUNT = 3;
  private static final int RETRY_SLEEP_DURATION_MS = 1000;

  /**
   * Internal class to hold all context for a single transactional call.
   */
  private static class TelecomCtsVoipCall {
    public final CallControl control;
    public final int direction;
    public int callState;
    public CallEndpoint currentEndpoint;
    public List<CallEndpoint> availableEndpoints = new ArrayList<>();
    public boolean shouldAcceptRequests = true;

    public TelecomCtsVoipCall(CallControl control, int direction, int initialState) {
      this.control = control;
      this.direction = direction;
      this.callState = initialState;
    }
  }

  private final Context context;
  private final TelecomManager telecomManager;
  private final Executor executor;
  private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();

  private static final ConcurrentHashMap<String, TelecomCtsVoipCall> mCalls =
      new ConcurrentHashMap<>();
  private static final ConcurrentHashMap<CallControl, String> mControlToIdMap =
      new ConcurrentHashMap<>();

  private static final String ACCOUNT_ID = "mobly_transactional_account";
  private static final String DEFAULT_SCHEME = "Mobly";
  private PhoneAccountHandle handle;

  public TelecomTransactionalSnippet() {
    context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    executor = Executors.newSingleThreadExecutor();
    telecomManager = context.getSystemService(TelecomManager.class);
  }

  @VisibleForTesting
  public TelecomTransactionalSnippet(
      Context context, TelecomManager telecomManager, Executor executor) {
    this.context = context;
    this.telecomManager = telecomManager;
    this.executor = executor;
  }

  private PhoneAccountHandle getPhoneAccountHandle() {
    if (handle == null) {
      handle = new PhoneAccountHandle(
          new ComponentName(context, TelecomTransactionalSnippet.class), ACCOUNT_ID);
    }
    return handle;
  }

  private void handleCallDisconnected(String callId) {
    if (callId == null) return;
    TelecomCtsVoipCall call = mCalls.get(callId);
    if (call != null) {
      Log.i("handleCallDisconnected: Cleaning up " + callId);
      call.callState = Call.STATE_DISCONNECTED;
      mControlToIdMap.remove(call.control);
      mCalls.remove(callId);
    }
  }


  private PhoneAccount getPhoneAccount() {
    PhoneAccountHandle accountHandle = getPhoneAccountHandle();
    return new PhoneAccount.Builder(accountHandle, ACCOUNT_LABEL)
        .setCapabilities(
            PhoneAccount.CAPABILITY_SUPPORTS_TRANSACTIONAL_OPERATIONS
                | PhoneAccount.CAPABILITY_VIDEO_CALLING)
        .build();
  }

  @Rpc(description = "Register a transactional PhoneAccount")
  @CanIgnoreReturnValue
  public String registerTransactionalPhoneAccount() {
    PhoneAccount account = getPhoneAccount();
    telecomManager.registerPhoneAccount(account);
    return getPhoneAccountHandle().getId();
  }

  @Rpc(description = "Unregister the transactional PhoneAccount")
  public void unregisterTransactionalPhoneAccount() {
    if (handle != null) {
      telecomManager.unregisterPhoneAccount(handle);
      handle = null;
    }
    cleanup();
  }

  private void cleanup() {
    mCalls.clear();
  }

  @Rpc(description = "Returns true if the transactional phone account is enabled.")
  public boolean isTransactionalTestAccountEnabled() {
    PhoneAccountHandle accountHandle = getPhoneAccountHandle();
    if (accountHandle == null) return false;
    PhoneAccount account = telecomManager.getPhoneAccount(accountHandle);
    return account != null
        && account.isEnabled()
        && account.hasCapabilities(PhoneAccount.CAPABILITY_SUPPORTS_TRANSACTIONAL_OPERATIONS);
  }

  @Rpc(description = "Adds a new outgoing transactional call")
  public String addTransactionalCall(String phoneNumber) throws Exception {
    if (handle == null) registerTransactionalPhoneAccount();
    Uri address = Uri.fromParts(DEFAULT_SCHEME, phoneNumber, null);
    CallAttributes attributes = new CallAttributes.Builder(
        handle, CallAttributes.DIRECTION_OUTGOING, CALL_DISPLAY_NAME, address)
        .setCallCapabilities(CallAttributes.SUPPORTS_SET_INACTIVE)
        .build();
    return internalAddCall(attributes);
  }

  @Rpc(description = "Adds a new incoming transactional call")
  public String addIncomingVoipCall(String phoneNumber) throws Exception {
    if (handle == null) registerTransactionalPhoneAccount();
    Uri address = Uri.fromParts(DEFAULT_SCHEME, phoneNumber, null);
    CallAttributes attributes = new CallAttributes.Builder(
        handle, CallAttributes.DIRECTION_INCOMING, CALL_DISPLAY_NAME, address)
        .setCallCapabilities(CallAttributes.SUPPORTS_SET_INACTIVE)
        .build();
    return internalAddCall(attributes);
  }

  private String internalAddCall(@NonNull CallAttributes attributes) throws Exception {
    final CountDownLatch latch = new CountDownLatch(1);
    final AtomicReference<TelecomCtsVoipCall> callRef = new AtomicReference<>();
    final AtomicReference<CallException> exceptionResult = new AtomicReference<>();
    final AtomicReference<String> callIdRef = new AtomicReference<>();

    CallControlCallback controlCallback = new CallControlCallback() {
      @Override
      public void onDisconnect(@NonNull DisconnectCause cause,
          @NonNull Consumer<Boolean> callback) {
        String callId = callIdRef.get();
        TelecomCtsVoipCall call = mCalls.get(callId);
        if (callId != null) {
          Log.i("External disconnect for call: " + callId + " due to " + cause);
          handleCallDisconnected(callId);
        }
        boolean shouldAccept = (call == null) || call.shouldAcceptRequests;
        if (shouldAccept) {
          handleCallDisconnected(callId);
        }
        callback.accept(shouldAccept);
      }

      @Override
      public void onSetActive(@NonNull Consumer<Boolean> callback) {
        String callId = callIdRef.get();
        TelecomCtsVoipCall call = mCalls.get(callId);
        boolean shouldAccept = (call != null) && call.shouldAcceptRequests;
        if (shouldAccept) {
          updateCallState(callIdRef.get(), Call.STATE_ACTIVE);
        }
        callback.accept(shouldAccept);
      }

      @Override
      public void onSetInactive(@NonNull Consumer<Boolean> callback) {
        String callId = callIdRef.get();
        TelecomCtsVoipCall call = mCalls.get(callId);
        boolean shouldAccept = (call != null) && call.shouldAcceptRequests;
        if (shouldAccept) {
          updateCallState(callIdRef.get(), Call.STATE_HOLDING);
        }
        callback.accept(shouldAccept);
      }

      @Override
      public void onAnswer(int videoState, @NonNull Consumer<Boolean> callback) {
        String callId = callIdRef.get();
        TelecomCtsVoipCall call = mCalls.get(callId);
        boolean shouldAccept = (call != null) && call.shouldAcceptRequests;
        if (shouldAccept) {
          updateCallState(callIdRef.get(), Call.STATE_ACTIVE);
        }
        callback.accept(shouldAccept);
      }

      @Override
      public void onCallStreamingStarted(@NonNull Consumer<Boolean> callback) {
        String callId = callIdRef.get();
        TelecomCtsVoipCall call = mCalls.get(callId);
        boolean shouldAccept = (call != null) && call.shouldAcceptRequests;
        if (shouldAccept) {
          updateCallState(callIdRef.get(), Call.STATE_ACTIVE);
        }
        callback.accept(shouldAccept);
      }
    };

    CallEventCallback eventCallback = new CallEventCallback() {
      @Override
      public void onAvailableCallEndpointsChanged(@NonNull List<CallEndpoint> endpoints) {
        String callId = callIdRef.get();
        if (callId != null) {
          TelecomCtsVoipCall call = mCalls.get(callId);
          if (call != null) {
            call.availableEndpoints = endpoints;
            SnippetEvent event = new SnippetEvent(callId, EVENT_AVAILABLE_ENDPOINTS_CHANGED);
            EventCache.getInstance().postEvent(event);
          }
        }
      }

      @Override
      public void onCallEndpointChanged(@NonNull CallEndpoint endpoint) {
        String callId = callIdRef.get();
        if (callId != null) {
          TelecomCtsVoipCall call = mCalls.get(callId);
          if (call != null) call.currentEndpoint = endpoint;
        }
      }

      @Override
      public void onMuteStateChanged(boolean isMuted) {
        Log.d("onMuteStateChanged: isMuted=" + isMuted);
      }

      @Override
      public void onCallStreamingFailed(int reason) {
        Log.d("onCallStreamingFailed: reason=" + reason);
      }

      @Override
      public void onEvent(@NonNull String event, @NonNull Bundle extras) {
        Log.d("onEvent received: " + event);
      }
    };

    OutcomeReceiver<CallControl, CallException> addCallReceiver = new OutcomeReceiver<>() {
      @Override
      public void onResult(CallControl callControl) {
        String callId = callControl.getCallId().toString();
        callIdRef.set(callId);

        int initialState = (attributes.getDirection() == CallAttributes.DIRECTION_OUTGOING)
            ? Call.STATE_DIALING : Call.STATE_RINGING;

        TelecomCtsVoipCall newCall = new TelecomCtsVoipCall(
            callControl, attributes.getDirection(), initialState);

        mCalls.put(callId, newCall);
        mControlToIdMap.put(callControl, callId);
        callRef.set(newCall);
        latch.countDown();
      }

      @Override
      public void onError(@NonNull CallException exception) {
        Log.e("addCall onError: " + exception.getMessage());
        exceptionResult.set(exception);
        latch.countDown();
      }
    };

    telecomManager.addCall(
        attributes, executor, addCallReceiver, controlCallback, eventCallback);
    if (!latch.await(10, SECONDS)) {
      throw new Exception("Timed out waiting for addCall");
    }
    if (exceptionResult.get() != null) throw exceptionResult.get();
    if (callRef.get() == null) throw new Exception("addCall failed, CallControl was null");

    return callIdRef.get();
  }

  private void updateCallState(String callId, int state) {
    if (callId == null) return;
    TelecomCtsVoipCall call = mCalls.get(callId);
    if (call != null) call.callState = state;
  }

  private void callControlAction(
      String action, TelecomCtsVoipCall call, Object... objects) throws Exception {
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<CallException> exceptionResult = new AtomicReference<>();

        OutcomeReceiver<Void, CallException> outcome = new OutcomeReceiver<Void, CallException>() {
          @Override
          public void onResult(Void result) {
            latch.countDown();
          }
          @Override
          public void onError(@NonNull CallException exception) {
            exceptionResult.set(exception);
            latch.countDown();
          }
        };

      switch (action) {
        case SET_ACTIVE:
          call.control.setActive(executor, outcome);
          break;
        case SET_INACTIVE:
          call.control.setInactive(executor, outcome);
          break;
        case ANSWER:
          int videoState = (objects.length > 0) ? (int) objects[0] : CallAttributes.AUDIO_CALL;
          call.control.answer(videoState, executor, outcome);
          break;
        case DISCONNECT:
          DisconnectCause cause = (objects.length > 0)
            ? new DisconnectCause((int) objects[0])
            : new DisconnectCause(DisconnectCause.LOCAL);
          call.control.disconnect(cause, executor, outcome);
          break;
        default:
        throw new IllegalArgumentException("Unknown action: " + action);
      }

      if (!latch.await(5, SECONDS)) {
        throw new Exception("Action " + action + " timed out");
      }

      if (exceptionResult.get() != null) {
        throw exceptionResult.get();
      }
  }

  @Rpc(description = "Sets a transactional call to Active state")
  public void setCallActive(String callId) throws Exception {
    callControlAction(SET_ACTIVE, getCallOrThrow(callId));
    updateCallState(callId, Call.STATE_ACTIVE);
  }

  @Rpc(description = "Verify if audio hardware path is established for the call.")
  public boolean isAudioPathActive() {
    AudioManager am = context.getSystemService(AudioManager.class);
    android.media.AudioDeviceInfo commDevice = am.getCommunicationDevice();
    if (commDevice != null) {
      Log.i("isAudioPathActive: Path established via " + commDevice.getProductName());
      return true;
    }
    Log.w("isAudioPathActive: No communication device assigned yet.");
    return false;
  }


  @Rpc(
      description = "Sets whether the next incoming control requests should be accepted.")
  public void setShouldAcceptRequests(String callId, boolean shouldAccept) throws Exception {
    TelecomCtsVoipCall call = getCallOrThrow(callId);
    call.shouldAcceptRequests = shouldAccept;
    Log.i("setShouldAcceptRequests for " + callId + " to " + shouldAccept);
  }

  @Rpc(description = "Answers a ringing transactional call")
  public void answerTransactionalCall(String callId, int videoState) throws Exception {
    callControlAction(ANSWER, getCallOrThrow(callId), videoState);
    updateCallState(callId, Call.STATE_ACTIVE);
  }

  @Rpc(description = "Switches audio to a specific endpoint type.")
  public void switchAudioToEndpointType(String callId, int endpointType, @RpcOptional String name)
      throws Exception {
    TelecomCtsVoipCall call = getCallOrThrow(callId);
    CallEndpoint target = null;

    for (CallEndpoint ep : call.availableEndpoints) {
      if (ep.getEndpointType() == endpointType
          && (isNullOrEmpty(name) || ep.getEndpointName().toString().equals(name))) {
        target = ep;
        break;
      }
    }

    if (target == null) throw new Exception("Endpoint not found: " + endpointType);

    int retry = 1;
    while (retry <= MAX_RETRY_COUNT) {
      final CountDownLatch latch = new CountDownLatch(1);
      final AtomicReference<CallException> err = new AtomicReference<>();

      call.control.requestCallEndpointChange(
          target, executor, new OutcomeReceiver<Void, CallException>() {
            @Override
            public void onResult(Void r) { latch.countDown(); }
            @Override
            public void onError(@NonNull CallException e) { err.set(e); latch.countDown(); }
          });

      if (!latch.await(3, SECONDS)) throw new Exception("Timeout endpoint change");
      if (err.get() == null) return;

      if (err.get().getCode() == CallException.CODE_ERROR_UNKNOWN) {
        Log.w("Caught CODE_ERROR_UNKNOWN, retrying...");
        final CountDownLatch retryLatch = new CountDownLatch(1);
        scheduler.schedule(() -> {
          retryLatch.countDown();
        }, RETRY_SLEEP_DURATION_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
        retryLatch.await();
        retry++;
      } else {
        throw err.get();
      }
    }
  }

  @Rpc(description = "Gets the internally tracked state of a transactional call.")
  public int getTransactionCallState(String callId) {
    TelecomCtsVoipCall call = mCalls.get(callId);
    return (call == null) ? Call.STATE_DISCONNECTED : call.callState;
  }

  @Rpc(description = "Gets the internally tracked CallEndpoint type for a call.")
  public int getTransactionCallEndpointType(String callId) {
    TelecomCtsVoipCall call = mCalls.get(callId);
    return (call == null || call.currentEndpoint == null)
        ? -1 : call.currentEndpoint.getEndpointType();
  }

  @Rpc(description = "Gets the count of currently tracked transactional calls.")
  public int getTransactionalCallCount() {
    return mCalls.size();
  }

  @Rpc(description = "Gets the number of calls for a specific direction.")
  public int getNumberOfCallsInDirection(int direction) {
    int count = 0;
    for (TelecomCtsVoipCall call : mCalls.values()) {
      if (call.direction == direction) {
        count++;
      }
    }
    return count;
  }

 @Rpc(description = "Disconnects a transactional call")
  public void hangupTransactionalCall(String callId) throws Exception {
    callControlAction(DISCONNECT, getCallOrThrow(callId), DisconnectCause.LOCAL);
    handleCallDisconnected(callId);
  }

  @Rpc(description = "Returns the current audio mode from AudioManager.")
  public int getAudioMode() {
    AudioManager am = context.getSystemService(AudioManager.class);
    int mode = am.getMode();
    Log.d("Current Audio Mode: " + mode);
    return mode;
  }

  private TelecomCtsVoipCall getCallOrThrow(String callId) throws Exception {
    TelecomCtsVoipCall call = mCalls.get(callId);
    if (call == null) throw new Exception("Call ID not found: " + callId);
    return call;
  }

  @Override
  public void shutdown() {
    for (String id : mCalls.keySet()) {
      try {
        hangupTransactionalCall(id);
      } catch (Exception ignored) {
        // Ignore exception during shutdown.
      }
    }
    cleanup();
    if (handle != null) unregisterTransactionalPhoneAccount();
  }
}