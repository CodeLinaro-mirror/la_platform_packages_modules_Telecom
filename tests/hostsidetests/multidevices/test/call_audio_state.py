"""Constants and classes for representing Telecom CallAudioState."""

import enum


@enum.unique
class CallAudioRoute(enum.IntEnum):
  """Encapsulates the telecom audio state.

  Reference: https://developer.android.com/reference/android/telecom/CallAudioState

  Attributes:
    EARPIECE: The audio route is the earpiece.
    BLUETOOTH: The audio route is a bluetooth device.
    WIRED_HEADSET: The audio route is a wired headset.
    SPEAKER: The audio route is the speakerphone.
    STREAMING: The audio route is external streaming.
  """
  EARPIECE = 1
  BLUETOOTH = 2
  WIRED_HEADSET = 4
  SPEAKER = 8
  STREAMING = 16


@enum.unique
class CallEndpoint(enum.IntEnum):
  """Encapsulates the telecom endpoint state.

  Reference: https://developer.android.com/reference/android/telecom/CallEndpoint

  Attributes:
    EARPIECE: The audio endpoint is the earpiece.
    BLUETOOTH: The audio endpoint is a bluetooth device.
    WIRED_HEADSET: The audio endpoint is a wired headset.
    SPEAKER: The audio endpoint is the speakerphone.
    STREAMING: The audio endpoint is external streaming.
  """
  EARPIECE = 1
  BLUETOOTH = 2
  WIRED_HEADSET = 3
  SPEAKER = 4
  STREAMING = 5


class CallAudioState:
  """Represents audio route and endpoint state for a call.

    This class provides helper methods to generate dictionaries containing both
    legacy 'audioRoute' (CallAudioRoute) and modern 'endpointType' (CallEndpoint)
    values, ensuring compatibility across different Android SDK versions.

    Attributes:
      get_earpiece_state: Returns a dict for earpiece routing.
      get_bluetooth_state: Returns a dict for bluetooth routing.
      get_wired_headset_state: Returns a dict for wired headset routing.
      get_speaker_state: Returns a dict for speakerphone routing.
      get_streaming_state: Returns a dict for external streaming routing.
  """

  @classmethod
  def get_earpiece_state(cls) -> dict[str, int]:
    return {
        'audioRoute': CallAudioRoute.EARPIECE,
        'endpointType': CallEndpoint.EARPIECE,
    }

  @classmethod
  def get_bluetooth_state(cls) -> dict[str, int]:
    return {
        'audioRoute': CallAudioRoute.BLUETOOTH,
        'endpointType': CallEndpoint.BLUETOOTH,
    }

  @classmethod
  def get_wired_headset_state(cls) -> dict[str, int]:
    return {
        'audioRoute': CallAudioRoute.WIRED_HEADSET,
        'endpointType': CallEndpoint.WIRED_HEADSET,
    }

  @classmethod
  def get_speaker_state(cls) -> dict[str, int]:
    return {
        'audioRoute': CallAudioRoute.SPEAKER,
        'endpointType': CallEndpoint.SPEAKER,
    }

  @classmethod
  def get_streaming_state(cls) -> dict[str, int]:
    return {
        'audioRoute': CallAudioRoute.STREAMING,
        'endpointType': CallEndpoint.STREAMING,
    }
