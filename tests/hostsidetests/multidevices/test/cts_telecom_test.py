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
"""Test cases for Telecom."""

import datetime
import logging
import time

from android.platform.test.annotations import ApiTest, CddTest
from mobly import asserts
from mobly import base_test
from mobly import records
from mobly import test_runner
from mobly import utils as mobly_utils
from mobly.controllers import android_device
from mobly.controllers.android_device_lib import adb as adb_lib

import telecom_utils
import call_audio_state

_TELECOM_SNIPPET_PKG = 'com.google.snippet.telecom'

_IN_CALL_ACTIVITY = 'com.google.snippet.telecom/.InCallActivity'

_FEATURE_TELEPHONY = 'android.hardware.telephony'
_FEATURE_TELEPHONY_CALLING = 'android.hardware.telephony.calling'
_FEATURE_WATCH = 'android.hardware.type.watch'

_IN_CALL_DURATION = datetime.timedelta(seconds=10)
_WAIT_CALL_RINGING_TIMEOUT = datetime.timedelta(seconds=30)
_WAIT_SCREEN_LOCK_TIMEOUT = datetime.timedelta(seconds=3)


class CtsTelecomTest(base_test.BaseTestClass):

  ad: android_device.AndroidDevice
  ref: android_device.AndroidDevice

  def _setup_android_device(self, ad: android_device.AndroidDevice) -> None:
    ad.load_snippet('tele', _TELECOM_SNIPPET_PKG)

  def setup_class(self) -> None:
    self.ads = self.register_controller(android_device, min_number=2)
    self.ad, self.ref, *_ = self.ads

    for device in (self.ad, self.ref):
      telecom_utils.abort_class_if_no_feature(device, _FEATURE_TELEPHONY)

    mobly_utils.concurrent_exec(
        self._setup_android_device,
        [[self.ad], [self.ref]],
        raise_on_exception=True,
    )
    target_serial = self.user_params.get('dut_serial')
    if target_serial and self.ref.serial == target_serial:
        self.ad.log.info('Swapping roles: %s is the real DUT', target_serial)
        self.ad, self.ref = self.ref, self.ad

    self.ad.label = 'dut'
    self.ref.label = 'ref'

    self.ad.phone_number = telecom_utils.get_phone_number(self.ad, self.user_params)
    self.ref.phone_number = telecom_utils.get_phone_number(self.ref, self.user_params)

  def teardown_test(self) -> None:
    mobly_utils.concurrent_exec(
        telecom_utils.force_cleanup,
        [[self.ad], [self.ref]],
        raise_on_exception=False,
    )

    mobly_utils.concurrent_exec(
        lambda d: d.services.create_output_excerpts_all(self.current_test_info),
        [[self.ad], [self.ref]],
        raise_on_exception=True,
    )

  def on_fail(self, record: records.TestResultRecord) -> None:
    logging.info('Taking bug reports, this may take a while...')
    android_device.take_bug_reports(
        [self.ad, self.ref], destination=self.current_test_info.output_path
    )

  def _get_current_activity(self, ad: android_device.AndroidDevice) -> str:
    """Gets the current activity, empty string if screen is off."""
    try:
      return (
          ad.adb.shell([
              'dumpsys',
              'activity',
              'activities',
              '|',
              'grep',
              'topResumedActivity',
          ])
          .decode()
          .strip()
      )
    except adb_lib.AdbError as e:
      if not e.stdout and not e.stderr:
        return ''
      raise

  @ApiTest(apis=['android.telecom.InCallService()'])
  def test_incall_ui_shows_when_screen_locked(self) -> None:
    """Tests the InCallService visually appears above the lock screen."""
    for device in (self.ad, self.ref):
      telecom_utils.skip_if_no_feature(device, _FEATURE_TELEPHONY)
      telecom_utils.skip_if_not_voice_capable(device)

    mobly_utils.concurrent_exec(
        telecom_utils.set_default_dialer,
        [[self.ad, _TELECOM_SNIPPET_PKG], [self.ref, _TELECOM_SNIPPET_PKG]],
        raise_on_exception=True,
    )

    pin_code = '0000'
    self.ad.log.info('Set screen lock to PIN: %s', pin_code)
    self.ad.adb.shell(['locksettings', 'set-pin', pin_code])

    try:
      self.ad.log.info('Turn off the screen')
      self.ad.adb.shell('input keyevent KEYCODE_SLEEP')
      telecom_utils.wait_until_or_assert(
          lambda: not self.ad.tele.powerIsInteractive()
          and self.ad.tele.keyguardIsDeviceLocked(),
          error_msg='%s Failed to lock the screen' % self.ad,
          timeout=_WAIT_SCREEN_LOCK_TIMEOUT,
      )
      self.ad.log.info('Screen is locked')

      # Reference phone makes a call to the test phone.
      ref_call_id = telecom_utils.originate_call(self.ref, self.ad.phone_number)

      telecom_utils.wait_until_or_assert(
          lambda: _IN_CALL_ACTIVITY in self._get_current_activity(self.ad),
          error_msg=(
            '%s Failed to show in-call UI when device is locked' % self.ad
          ),
          timeout=_WAIT_CALL_RINGING_TIMEOUT,
      )
      self.ad.log.info('In-call UI is shown when screen is locked')

      ad_call_id = telecom_utils.terminate_call(self.ad, self.ref.phone_number)
      telecom_utils.monitor_call(
          self.ad, ad_call_id, _IN_CALL_DURATION
      )
      telecom_utils.end_call(self.ref, ref_call_id)
    finally:
      self.ad.log.info('Clear screen lock')
      self.ad.adb.shell(['locksettings', 'clear', '--old', pin_code])
      self.ad.log.info('Turn on the screen')
      self.ad.adb.shell('input keyevent KEYCODE_WAKEUP')
      mobly_utils.concurrent_exec(
          lambda d: d.tele.telecomEndAllCalls(),
          [[self.ad], [self.ref]],
          raise_on_exception=True,
      )
      mobly_utils.concurrent_exec(
          telecom_utils.reset_default_dialer,
          [[self.ad], [self.ref]],
          raise_on_exception=True,
      )

  @CddTest(requirements=['3.2.3.5/C-2-2', '7.4.1.2/C-1-1'])
  @ApiTest(apis=['android.telecom.ConnectionService()'])
  def test_call_audio_for_voice_and_voip_calls(self) -> None:
    """Tests call audio for voice and VoIP calls."""
    for device in (self.ad, self.ref):
      telecom_utils.skip_if_no_feature(device, _FEATURE_TELEPHONY_CALLING)
      telecom_utils.skip_if_has_feature(device, _FEATURE_WATCH)
      telecom_utils.skip_if_not_voice_capable(device)

    try:
      mobly_utils.concurrent_exec(
          telecom_utils.set_default_dialer,
          [[self.ad, _TELECOM_SNIPPET_PKG], [self.ref, _TELECOM_SNIPPET_PKG]],
          raise_on_exception=True,
      )

      self.ad.tele.registerTransactionalPhoneAccount()
      asserts.assert_true(
          self.ad.tele.isTransactionalTestAccountEnabled(),
          f'{self.ad} Transactional test account is not enabled.'
      )

      self.ad.log.info('Adding an incoming VoIP call')
      voip_call_id = self.ad.tele.addIncomingVoipCall("5550101")

      telecom_utils.wait_until_or_assert(
          lambda: self.ad.tele.getTransactionCallState(voip_call_id)
          == telecom_utils.CallState.STATE_RINGING,
          error_msg=f'{self.ad} Failed to reach STATE_RINGING',
          timeout=telecom_utils.WAIT_CALL_CONNECTED_TIMEOUT,
      )

      self.ad.tele.answerTransactionalCall(voip_call_id, telecom_utils.CallMediaType.AUDIO_CALL)

      telecom_utils.verify_voip_call_active(
          self.ad, voip_call_id, telecom_utils.CallAttributes.DIRECTION_INCOMING
      )
      self.ad.log.info('VoIP call is ACTIVE and verified')

      telecom_utils.wait_until_or_assert(
          lambda: self.ad.tele.getAudioMode() == telecom_utils.AudioMode.MODE_IN_COMMUNICATION,
          error_msg=f'{self.ad} Failed to switch to MODE_IN_COMMUNICATION',
          timeout=datetime.timedelta(seconds=5)
      )

      self.ad.log.info('Verifying hardware audio path is established')
      telecom_utils.wait_until_or_assert(
          lambda: self.ad.tele.isAudioPathActive(),
          error_msg=f'{self.ad} Audio is not active (no recording/playing detected)',
          timeout=datetime.timedelta(seconds=3)
      )

      # Use default dialer to make a call.
      self.ad.log.info('Originating call to %s', self.ref.phone_number)
      ad_sim_call_id = self.ad.tele.telecomPlaceCall(
          self.ref.phone_number,
          False,  # startWithSpeakerphone
          0,  # videoState
          True,  # shouldDefaultDialerSet
      )
      self.ad.log.info('Call with %s is placed', self.ref.phone_number)
      ref_sim_call_id = telecom_utils.terminate_call(self.ref, self.ad.phone_number)

      telecom_utils.wait_until_or_assert(
          lambda: self.ad.tele.getAudioMode() == telecom_utils.AudioMode.MODE_IN_CALL,
          error_msg=f'{self.ad} Failed to switch audio mode to MODE_IN_CALL for SIM calls',
          timeout=telecom_utils.WAIT_CALL_ACTIVE_TIMEOUT
      )
      self.ad.log.info('Verifying hardware audio path is established')
      telecom_utils.wait_until_or_assert(
          lambda: self.ad.tele.isAudioPathActive(),
          error_msg=f'{self.ad} Audio is not active (no recording/playing detected)',
          timeout=datetime.timedelta(seconds=3)
      )
      self.ad.log.info('Ending SIM call with ID: %s', ref_sim_call_id)
      telecom_utils.end_call(self.ref, ref_sim_call_id)

      telecom_utils.wait_until_or_assert(
          lambda: self.ad.tele.telecomGetCallState(ad_sim_call_id)
          == telecom_utils.CallState.STATE_DISCONNECTED,
          error_msg=(
              f'{self.ad} Failed to end the ongoing Mobile call with'
              f' {self.ref.phone_number}'
          ),
          timeout=telecom_utils.WAIT_CALL_CONNECTED_TIMEOUT,
      )

      self.ad.log.info('Resuming (unholding) the transactional VoIP call')
      self.ad.tele.setCallActive(voip_call_id)
      self.ad.log.info('Transactional VoIP call is active again')

      telecom_utils.wait_until_or_assert(
          lambda: self.ad.tele.getAudioMode() == telecom_utils.AudioMode.MODE_IN_COMMUNICATION,
          error_msg=f'{self.ad} Failed to switch to MODE_IN_COMMUNICATION',
          timeout=datetime.timedelta(seconds=5)
      )
      self.ad.log.info('Verifying hardware audio path is established')
      telecom_utils.wait_until_or_assert(
          lambda: self.ad.tele.isAudioPathActive(),
          error_msg=f'{self.ad} Audio is not active (no recording/playing detected)',
          timeout=datetime.timedelta(seconds=3)
      )
      self.ad.log.info('Disconnecting the transactional VoIP call')
      self.ad.tele.hangupTransactionalCall(voip_call_id)

      telecom_utils.wait_until_or_assert(
          lambda: self.ad.tele.getTransactionCallState(voip_call_id)
          == telecom_utils.CallState.STATE_DISCONNECTED,
          error_msg=(
              f'{self.ad} Failed to get the call state to'
              f' {telecom_utils.CallState.STATE_DISCONNECTED}'
          ),
          timeout=telecom_utils.WAIT_CALL_CONNECTED_TIMEOUT,
      )
      self.ad.log.info('Transactional VoIP call is disconnected')

      self.ad.log.info('Verifying system audio is back to MODE_NORMAL (0)')
      telecom_utils.wait_until_or_assert(
          lambda: self.ad.tele.getAudioMode() == telecom_utils.AudioMode.MODE_NORMAL,
          error_msg=f'{self.ad} Failed to reset audio mode to MODE_NORMAL after call ended',
          timeout=datetime.timedelta(seconds=5)
      )
      self.ad.log.info('Verifying hardware audio path is established')
      telecom_utils.wait_until_or_assert(
          lambda: self.ad.tele.isAudioPathActive(),
          error_msg=f'{self.ad} Audio is not active (no recording/playing detected)',
          timeout=datetime.timedelta(seconds=3)
      )
      self.ad.log.info('System audio resources released successfully (No Audio)')

    finally:
      self.ad.log.info('Cleaning up: Unregistering transactional phone account')
      self.ad.tele.unregisterTransactionalPhoneAccount()
      telecom_utils.reset_default_dialer(self.ref)


if __name__ == '__main__':
  test_runner.main()
