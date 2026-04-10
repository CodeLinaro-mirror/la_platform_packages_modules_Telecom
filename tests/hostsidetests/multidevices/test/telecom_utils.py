#  Copyright (C) 2025 The Android Open Source Project
#
#  Licensed under the Apache License, Version 2.0 (the "License");
#  you may not use this file except in compliance with the License.
#  You may obtain a copy of the License at
#
#       http://www.apache.org/licenses/LICENSE-2.0
#
#  Unless required by applicable law or agreed to in writing, software
#  distributed under the License is distributed on an "AS IS" BASIS,
#  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
#  See the License for the specific language governing permissions and
#  limitations under the License.

# Lint as: python3
"""Utils for calling Telecom related APIs."""

from collections.abc import Callable
from typing import Any
import datetime
import enum
import time

from mobly import asserts
from mobly.controllers import android_device

_DELAY_BETWEEN_ACTIONS = datetime.timedelta(seconds=1)
_DELAY_BETWEEN_CALL_STATE_CHECKS = datetime.timedelta(seconds=1)
WAIT_CALL_CONNECTED_TIMEOUT = datetime.timedelta(seconds=20)
_WAIT_CALL_DISCONNECTED_TIMEOUT = datetime.timedelta(seconds=10)
_WAIT_CALL_RINGING_TIMEOUT = datetime.timedelta(seconds=30)
WAIT_CALL_ACTIVE_TIMEOUT  = datetime.timedelta(seconds=15)

_ERROR_MSG_FAILED_TO_RECEIVE_CALL = (
    '{ad} Failed to receive call from {remote_phone_number} within {timeout} seconds. '
    'Possible reasons:\n'
    '1. If you configured `dut_phone_number`, whether the configured value is correct.\n'
    '2. Whether the 2 devices can make phone calls correctly.\n'
    '3. Concurrency conflict: An active VoIP/Transactional call might be blocking '
    'the SIM call if holdable capabilities (e.g., SUPPORTS_SET_INACTIVE) are not '
    'correctly signaled.'
)

@enum.unique
class CallAttributes(enum.IntEnum):
  """A set of properties that define a new Call.

  https://developer.android.com/reference/android/telecom/CallAttributes

  Attributes:
    DIRECTION_UNKNOWN: Unknown call direction.
    DIRECTION_INCOMING: Incoming call.
    DIRECTION_OUTGOING: Outgoing call.
  """

  DIRECTION_UNKNOWN = 0
  DIRECTION_INCOMING = 1
  DIRECTION_OUTGOING = 2

@enum.unique
class CallState(enum.IntEnum):
  """Represents the state of a call."""

  STATE_NEW = 0
  STATE_DIALING = 1
  STATE_RINGING = 2
  STATE_HOLDING = 3
  STATE_ACTIVE = 4
  STATE_DISCONNECTED = 7
  STATE_SELECT_PHONE_ACCOUNT = 8
  STATE_CONNECTING = 9
  STATE_DISCONNECTING = 10
  STATE_PULLING_CALL = 11
  STATE_AUDIO_PROCESSING = 12
  STATE_SIMULATED_RINGING = 13

@enum.unique
class AudioMode(enum.IntEnum):
  """Call configuration audio path

  Attributes:
    MODE_NORMAL: Normal mode.
    MODE_RINGTONE: Ringing mode.
    MODE_IN_CALL: Traditional voice call mode.
    MODE_IN_COMMUNICATION: Audio communication mode.
    MODE_CALL_SCREENING: Call filtering mode.
  """

  MODE_NORMAL = 0
  MODE_RINGTONE = 1
  MODE_IN_CALL = 2
  MODE_IN_COMMUNICATION = 3
  MODE_CALL_SCREENING = 4

@enum.unique
class CallMediaType(enum.IntEnum):
  """Call Type.

  https://developer.android.com/reference/android/telecom/CallAttributes

  Attributes:
    AUDIO_CALL: Used when answering or dialing a call to indicate that the call
      does not have a video component.
    VIDEO_CALL: Indicates video transmission is supported.
  """

  AUDIO_CALL = 1
  VIDEO_CALL = 2

@enum.unique
class CallType(enum.IntEnum):
  """The type of a call.

  Attributes:
    UNKNOWN: Unknown call type.
    LEGACY: Traditional circuit-switched voice call (e.g., 2G/3G).
    ViLTE: Video over LTE.
    VOLTE: Voice over LTE.
    VOWIFI: Voice over Wi-Fi.
  """

  UNKNOWN = 0
  LEGACY = 1
  VILTE = 2
  VOLTE = 3
  VOWIFI = 4


def has_feature(ad: android_device.AndroidDevice, feature: str) -> bool:
  """Checks if the device has the specified feature."""
  return (
      f'feature:{feature}\n'.encode('utf-8')
      in ad.adb.shell(['pm', 'list', 'features'])
  )


def abort_class_if_no_feature(
    ad: android_device.AndroidDevice, feature: str
) -> None:
  """Aborts the class if the device does not support the specified feature."""
  asserts.abort_class_if(
      not has_feature(ad, feature), f'{ad} must support {feature}'
  )


def skip_if_no_feature(
    ad: android_device.AndroidDevice, feature: str
) -> None:
  """Skips the test if the device does not support the specified feature."""
  asserts.skip_if(
      not has_feature(ad, feature), f'{ad} must support {feature}'
  )


def skip_if_has_feature(
    ad: android_device.AndroidDevice, feature: str
) -> None:
  """Skips the test if the device supports the specified feature."""
  asserts.skip_if(
      has_feature(ad, feature), f'{ad} must not support {feature}'
  )


def skip_if_not_voice_capable(ad: android_device.AndroidDevice) -> None:
  """Skips the test if the device is not voice capable."""
  asserts.skip_if(
      not ad.tele.telephonyIsVoiceCapable(), f'{ad} must be voice capable'
  )


def wait_until_or_assert(
    condition: Callable[[], bool],
    error_msg: str,
    timeout: datetime.timedelta,
) -> None:
  """Waits until the condition is met, or asserts if timeout.

  Args:
    condition: Represents the condition to wait for.
    error_msg: The error message to be included in the assertion failure.
    timeout: The maximum time to wait for the condition to be met.

  Raises:
    mobly.signals.TestFailure: When the condition is not met within the timeout.
  """
  end_time = time.monotonic() + timeout.total_seconds()
  while time.monotonic() < end_time:
    if condition():
      return
    time.sleep(_DELAY_BETWEEN_ACTIONS.total_seconds())
  asserts.fail(f'{error_msg} within {timeout.total_seconds()} seconds')


def originate_call(
    ad: android_device.AndroidDevice,
    remote_phone_number: str,
) -> str:
  """Originates a call from DUT to the specified number."""
  ad.log.info('Originating call to %s', remote_phone_number)
  call_id = ad.tele.telecomPlaceCall(remote_phone_number, False, 0, True)
  wait_until_or_assert(
      lambda: ad.tele.telecomGetCallState(call_id)
      == CallState.STATE_DIALING,
      error_msg=f'{ad} Failed to place call to {remote_phone_number}',
      timeout=WAIT_CALL_CONNECTED_TIMEOUT,
  )
  ad.log.info('Call %s to %s is placed', call_id, remote_phone_number)
  return call_id


def terminate_call(
    ad: android_device.AndroidDevice, remote_phone_number: str
) -> str:
  """Terminates a call from DUT to the specified number."""
  ad.log.info('Waiting for call from %s', remote_phone_number)
  wait_until_or_assert(
        lambda: ad.tele.getCallIdByPhoneNumber(remote_phone_number) is not None,
        error_msg=f'{ad} Failed to find call ID for number {remote_phone_number}',
        timeout=WAIT_CALL_CONNECTED_TIMEOUT,
  )
  call_id = ad.tele.getCallIdByPhoneNumber(remote_phone_number)
  ad.log.info('Found call id: %s', call_id)
  wait_until_or_assert(
      lambda: ad.tele.telecomGetCallState(call_id)
      == CallState.STATE_RINGING,
      error_msg=_ERROR_MSG_FAILED_TO_RECEIVE_CALL.format(
        ad=ad,
        remote_phone_number=remote_phone_number,
        timeout=_WAIT_CALL_RINGING_TIMEOUT.total_seconds()
      ),
      timeout=_WAIT_CALL_RINGING_TIMEOUT,
  )
  ad.log.info('Call from %s is ringing', remote_phone_number)

  ad.log.info('Terminating call from %s', remote_phone_number)
  ad.tele.telecomAcceptRingingCall(call_id)
  wait_until_or_assert(
      lambda: ad.tele.telecomGetCallState(call_id)
      == CallState.STATE_ACTIVE,
      error_msg=f'{ad} Failed to accept call from {call_id}',
      timeout=WAIT_CALL_CONNECTED_TIMEOUT,
  )
  ad.log.info('Call from %s is accepted', remote_phone_number)
  return call_id


def monitor_call(
    ad: android_device.AndroidDevice,
    call_id: str,
    call_duration: datetime.timedelta,
    call_type: CallType | None = None,
) -> None:
  """Monitors the ongoing call with the specified duration."""
  end_time = time.monotonic() + call_duration.total_seconds()
  while time.monotonic() < end_time:
    asserts.assert_equal(
        ad.tele.telecomGetCallState(call_id),
        CallState.STATE_ACTIVE,
        f'{ad} Call is disconnected during the call duration',
    )
    if call_type is not None:
      current_call_type = ad.tele.telecomGetCallType(call_id)
      asserts.assert_equal(
          current_call_type,
          call_type,
          f'{ad} Call is changed to {CallType(current_call_type).name},'
          f' expected: {call_type.name}',
      )
    time.sleep(_DELAY_BETWEEN_CALL_STATE_CHECKS.total_seconds())


def end_call(
    ad: android_device.AndroidDevice, call_id: str
) -> None:
  """Ends the ongoing call."""
  ad.log.info('Ending call with %s', call_id)
  ad.tele.telecomEndCall(call_id)
  wait_until_or_assert(
      lambda: ad.tele.telecomGetCallState(call_id)
      == CallState.STATE_DISCONNECTED,
      error_msg=(
          f'{ad} Failed to end the ongoing call with {call_id}'
      ),
      timeout=_WAIT_CALL_DISCONNECTED_TIMEOUT,
  )
  ad.log.info('Call with %s is ended', call_id)


def set_default_dialer(
    ad: android_device.AndroidDevice, package_name: str
) -> None:
  """Sets the default dialer to the specified package."""
  ad.adb.shell(['telecom', 'set-default-dialer', package_name])
  ad.log.info('Set default dialer to %s', package_name)


def reset_default_dialer(ad: android_device.AndroidDevice) -> None:
  """Resets the default dialer to the system dialer."""
  system_dialer = (
      ad.adb.shell(['telecom', 'get-system-dialer']).decode().strip()
  )
  ad.adb.shell(['telecom', 'set-default-dialer', system_dialer])
  ad.log.info('Reset default dialer to %s', system_dialer)

def get_phone_number(ad: android_device.AndroidDevice, user_params: dict[str, Any]) -> str:
  phone_number = ad.tele.telephonyGetPhoneNumber()
  if phone_number:
    return phone_number

  label = getattr(ad, 'label', '')
  param_key = f'{label}_phone_number'
  phone_number = user_params.get(param_key, '')

  if phone_number:
    ad.log.info('Matched %s by binding, assigning: %s', label, phone_number)
    return phone_number

  raise RuntimeError(
    'Failed to get phone number for %s. Ensure a SIM is present '
    'or provide it via --testparam %s=<number>' % (ad, param_key)
  )

def force_cleanup(ad: android_device.AndroidDevice) -> None:
    ad.log.info('Starting hard cleanup for device...')
    try:
        ad.tele.telecomEndAllCalls()
    except Exception:
        ad.log.exception('Note: No active calls to hang up or permission already revoked.')
    try:
        ad.tele.unregisterPhoneAccounts()
    except Exception:
        ad.log.exception('Note: No phone accounts to unregister.')
    try:
        reset_default_dialer(ad)
    except Exception as e:
        ad.log.exception('Failed to reset default dialer.')

    ad.log.info('Device cleanup complete.')

def verify_voip_call_active(
    ad: android_device.AndroidDevice,
    call_id: str,
    call_direction: CallAttributes,
        expected_call_count: int = 1,
) -> None:
  """Verifies the VoIP call state is STATE_ACTIVE."""
  wait_until_or_assert(
      lambda: ad.tele.getTransactionCallState(call_id)
      == CallState.STATE_ACTIVE,
      error_msg=(
          f'{ad} Failed to set the call state to {CallState.STATE_ACTIVE}'
      ),
      timeout=WAIT_CALL_CONNECTED_TIMEOUT,
  )
  # Verify the call count is 1 and the call direction is outgoing.
  call_count = ad.tele.getTransactionalCallCount()
  asserts.assert_equal(
      call_count,
      expected_call_count,
      f'Current transactional call count is {call_count} but expected 1',
  )
  call_count_in_direction = ad.tele.getNumberOfCallsInDirection(call_direction)
  asserts.assert_equal(
      call_count_in_direction,
      expected_call_count,
      f'Current call count in direction {call_direction} is'
      f' {call_count_in_direction} but expected 1',
  )