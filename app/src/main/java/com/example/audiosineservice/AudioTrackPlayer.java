package com.example.audiosineservice;

import static android.media.AudioAttributes.USAGE_MEDIA;
import static android.media.AudioFormat.CHANNEL_OUT_MONO;
import static android.media.AudioFormat.ENCODING_PCM_16BIT;
import static android.media.AudioTrack.MODE_STREAM;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Bundle;
import android.util.Log;

final class AudioTrackPlayer {

  private static final String TAG = "AudioTrackPlayer";
  private static final int SAMPLE_RATE = 48_000;
  private static final int MS_TO_SECONDS = 1_000;
  private static final double DURATION_MS = 100;
  private static final int WAIT_TIME_MS = 10;
  private static final int AUDIBLE_RANGE_BOTTOM = 20;
  private static final int AUDIBLE_RANGE_TOP = 20_000;

  private static final String AUDIOFOCUS_EXTRA_REQUEST_ZONE_ID =
    "android.media.audio.extra.AUDIOFOCUS_EXTRA_REQUEST_ZONE_ID";

  private static final AudioFormat AUDIO_FORMAT = new AudioFormat.Builder()
    .setChannelMask(CHANNEL_OUT_MONO)
    .setEncoding(ENCODING_PCM_16BIT)
    .setSampleRate(SAMPLE_RATE)
    .build();

  private final int mToneFreq;
  private final Context mContext;
  private final Object mLock = new Object();
  private Thread mThread;
  private volatile boolean mRunning = false;
  private int mZoneId = -1;
  private AudioDeviceInfo mPreferredDevice = null;

  AudioTrackPlayer(int toneFreq, Context context) {
    if (toneFreq < AUDIBLE_RANGE_BOTTOM || toneFreq > AUDIBLE_RANGE_TOP) {
      throw new IllegalArgumentException(
        "Tone frequency must be between " +
          AUDIBLE_RANGE_BOTTOM +
          " and " +
          AUDIBLE_RANGE_TOP
      );
    }
    mToneFreq = toneFreq;
    mContext = context;
    Log.i(TAG, "AudioTrackPlayer created: " + mToneFreq + " Hz");
  }

  void setZoneId(int zoneId) {
    synchronized (mLock) {
      mZoneId = zoneId;
      Log.i(TAG, "Zone ID set: " + zoneId);
    }
  }

  void setPreferredOutputDevice(AudioDeviceInfo device) {
    synchronized (mLock) {
      mPreferredDevice = device;
      if (device != null) {
        Log.i(TAG, "Preferred device set: " + device.getProductName());
      }
    }
  }

  void start() {
    synchronized (mLock) {
      if (!mRunning) {
        mRunning = true;
        Log.i(TAG, "Starting playback: " + mToneFreq + " Hz");
        startTrackLocked();
      }
    }
  }

  void stop() {
    synchronized (mLock) {
      mRunning = false;
      Log.i(TAG, "Stopping playback");
      if (mThread != null) {
        try {
          mThread.join(WAIT_TIME_MS);
          mThread = null;
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
      }
    }
  }

  private void startTrackLocked() {
    mThread = new Thread(
      () -> {
        Log.i(TAG, "Playback thread started");
        AudioTrack track = null;
        try {
          AudioAttributes audioAttributes = buildAudioAttributes();

          boolean isBluetoothDevice = false;
          synchronized (mLock) {
            if (mPreferredDevice != null) {
              int deviceType = mPreferredDevice.getType();
              isBluetoothDevice =
                (deviceType == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) ||
                (deviceType == AudioDeviceInfo.TYPE_BLUETOOTH_SCO);
            }
          }

          AudioTrack.Builder trackBuilder = new AudioTrack.Builder()
            .setAudioAttributes(audioAttributes)
            .setAudioFormat(AUDIO_FORMAT)
            .setTransferMode(MODE_STREAM);

          if (isBluetoothDevice) {
            AudioAttributes btAttributes = new AudioAttributes.Builder(
              audioAttributes
            )
              .setFlags(AudioAttributes.FLAG_DEEP_BUFFER)
              .build();
            trackBuilder.setAudioAttributes(btAttributes);
            Log.i(TAG, "Using DEEP_BUFFER for Bluetooth device");
          }

          track = trackBuilder.build();

          synchronized (mLock) {
            if (mPreferredDevice != null) {
              boolean success = track.setPreferredDevice(mPreferredDevice);
              if (success) {
                Log.i(TAG, "Routed to: " + mPreferredDevice.getProductName());
              }
            }
          }

          track.flush();
          track.play();

          short[] buffer = getBuffer();

          while (true) {
            synchronized (mLock) {
              if (!mRunning) break;
            }
            track.write(buffer, 0, buffer.length);
          }
        } catch (Exception e) {
          Log.e(TAG, "Error in playback thread", e);
        } finally {
          if (track != null) {
            track.stop();
            track.release();
          }
        }
      },
      TAG + ":PlaybackThread"
    );

    mThread.start();
  }

  private AudioAttributes buildAudioAttributes() {
    AudioAttributes.Builder builder = new AudioAttributes.Builder()
      .setUsage(USAGE_MEDIA)
      .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC);

    synchronized (mLock) {
      if (mZoneId >= 0) {
        Bundle bundle = new Bundle();
        bundle.putInt(AUDIOFOCUS_EXTRA_REQUEST_ZONE_ID, mZoneId);

        try {
          java.lang.reflect.Method addBundleMethod = builder
            .getClass()
            .getMethod("addBundle", Bundle.class);
          addBundleMethod.invoke(builder, bundle);
          Log.i(TAG, "Zone ID " + mZoneId + " added via addBundle()");
        } catch (NoSuchMethodException e) {
          try {
            java.lang.reflect.Method setBundleMethod = builder
              .getClass()
              .getMethod("setBundle", Bundle.class);
            setBundleMethod.invoke(builder, bundle);
            Log.i(TAG, "Zone ID " + mZoneId + " added via setBundle()");
          } catch (Exception e2) {
            Log.w(TAG, "Bundle methods not available", e2);
          }
        } catch (Exception e) {
          Log.e(TAG, "Error attaching zone bundle", e);
        }
      }
    }

    return builder.build();
  }

  private short[] getBuffer() {
    double periodMs = MS_TO_SECONDS / ((double) mToneFreq);
    double samplesInCycle = ((double) SAMPLE_RATE) / ((double) mToneFreq);
    int samplesInDuration = (int) ((DURATION_MS / periodMs) * samplesInCycle);
    short[] buffer = new short[samplesInDuration];
    double kw = (2 * Math.PI) / (SAMPLE_RATE / mToneFreq);

    for (int i = 0; i < samplesInDuration; ++i) {
      buffer[i] = (short) (Math.sin(kw * i) * Short.MAX_VALUE);
    }

    return buffer;
  }

  public boolean isPlaying() {
    synchronized (mLock) {
      return mRunning;
    }
  }
}
