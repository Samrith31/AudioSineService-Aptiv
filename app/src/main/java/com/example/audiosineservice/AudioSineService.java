package com.example.audiosineservice;

import static android.media.AudioAttributes.USAGE_MEDIA;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.car.Car;
import android.car.media.CarAudioManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;
import androidx.annotation.Nullable;

public class AudioSineService extends Service {

  private static final String TAG = "AudioSineService";
  private static final String CHANNEL_ID = "AudioSineServiceChannel";
  private static final int NOTIFICATION_ID = 1001;

  private AudioTrackPlayer mAudioTrackPlayer;
  private int mCurrentFrequency = 1000; // Default 1000 Hz
  private int mCurrentZoneId = -1; // -1 means default routing

  private Car mCar;
  private CarAudioManager mCarAudioManager;
  private AudioCommandReceiver mCommandReceiver;
  private AudioManager mAudioManager;
  private AudioDeviceCallback mAudioDeviceCallback;

  @Override
  public void onCreate() {
    super.onCreate();
    Log.i(TAG, "AudioSineService starting");

    createNotificationChannel();
    startForeground(
      NOTIFICATION_ID,
      createNotification("Audio Sine Service Running")
    );

    mAudioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
    initializeAudioDeviceCallback();
    initializeCarAudioManager();
    mAudioTrackPlayer = new AudioTrackPlayer(mCurrentFrequency, this);
    registerCommandReceiver();
    Log.i(TAG, "AudioSineService started");
  }

  private void initializeAudioDeviceCallback() {
    try {
      mAudioDeviceCallback = new AudioDeviceCallback() {
        @Override
        public void onAudioDevicesAdded(AudioDeviceInfo[] addedDevices) {
          for (AudioDeviceInfo device : addedDevices) {
            if (device.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) {
              Log.i(
                TAG,
                "A2DP device added: " +
                  device.getProductName() +
                  " [" +
                  device.getAddress() +
                  "]"
              );
              if (mAudioTrackPlayer != null && mAudioTrackPlayer.isPlaying()) {
                Log.i(TAG, "Routing active playback to new A2DP device");
                int currentFreq = mCurrentFrequency;
                mAudioTrackPlayer.stop();

                mAudioTrackPlayer = new AudioTrackPlayer(
                  currentFreq,
                  AudioSineService.this
                );
                mAudioTrackPlayer.setPreferredOutputDevice(device);

                if (mCurrentZoneId >= 0) {
                  mAudioTrackPlayer.setZoneId(mCurrentZoneId);
                }

                mAudioTrackPlayer.start();
                Log.i(
                  TAG,
                  "Successfully routed to: " + device.getProductName()
                );
                updateNotification("Playing → " + device.getProductName());
              }
            }
          }
        }

        @Override
        public void onAudioDevicesRemoved(AudioDeviceInfo[] removedDevices) {
          for (AudioDeviceInfo device : removedDevices) {
            if (device.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) {
              Log.i(TAG, "A2DP device removed: " + device.getProductName());
              if (mAudioTrackPlayer != null && mAudioTrackPlayer.isPlaying()) {
                Log.i(TAG, "Stopping playback - no A2DP device available");
                mAudioTrackPlayer.stop();
                updateNotification("Playback stopped - A2DP disconnected");
              }
            }
          }
        }
      };

      mAudioManager.registerAudioDeviceCallback(mAudioDeviceCallback, null);
      Log.i(TAG, "AudioDeviceCallback registered");
    } catch (Exception e) {
      Log.e(TAG, "Failed to initialize AudioDeviceCallback", e);
    }
  }

  private void initializeCarAudioManager() {
    try {
      mCar = Car.createCar(
        this,
        null,
        Car.CAR_WAIT_TIMEOUT_WAIT_FOREVER,
        (car, ready) -> {
          if (ready) {
            mCarAudioManager = (CarAudioManager) car.getCarManager(
              Car.AUDIO_SERVICE
            );
            if (mCarAudioManager != null) {
              Log.i(TAG, "CarAudioManager initialized");
            }
          }
        }
      );
    } catch (Exception e) {
      Log.e(TAG, "Failed to initialize CarAudioManager", e);
    }
  }

  @Override
  public int onStartCommand(Intent intent, int flags, int startId) {
    if (intent != null) {
      String action = intent.getAction();
      if (action != null) {
        handleCommand(action, intent);
      }
    }
    return START_STICKY;
  }

  private void handleCommand(String action, Intent intent) {
    switch (action) {
      case "PLAY_AUDIO":
        int frequency = intent.getIntExtra("frequency", mCurrentFrequency);
        playAudio(frequency);
        break;
      case "STOP_AUDIO":
        stopAudio();
        break;
      case "SET_FREQUENCY":
        int newFreq = intent.getIntExtra("frequency", 1000);
        setFrequency(newFreq);
        break;
      case "SET_ZONE":
        int zoneId = intent.getIntExtra("zoneId", -1);
        setZoneId(zoneId);
        break;
    }
  }

  public void playAudio(int frequency) {
    try {
      if (mAudioTrackPlayer != null && mAudioTrackPlayer.isPlaying()) {
        mAudioTrackPlayer.stop();
      }

      AudioDeviceInfo a2dpDevice = getA2dpAudioDevice();
      if (a2dpDevice == null) {
        Log.i(
          TAG,
          "No A2DP device found - no audio playback without A2DP device"
        );
        updateNotification("No audio - A2DP device required");
        return;
      }

      Log.i(
        TAG,
        "Found A2DP device: " +
          a2dpDevice.getProductName() +
          ", starting playback"
      );

      mCurrentFrequency = frequency;
      mAudioTrackPlayer = new AudioTrackPlayer(frequency, this);

      if (mCurrentZoneId >= 0) {
        mAudioTrackPlayer.setZoneId(mCurrentZoneId);
      }

      mAudioTrackPlayer.setPreferredOutputDevice(a2dpDevice);
      mAudioTrackPlayer.start();

      updateNotification(
        "Playing: " + frequency + " Hz → " + a2dpDevice.getProductName()
      );
    } catch (Exception e) {
      Log.e(TAG, "Error playing audio", e);
      updateNotification("Playback error");
    }
  }

  public void stopAudio() {
    if (mAudioTrackPlayer != null) {
      mAudioTrackPlayer.stop();
      updateNotification("Audio stopped");
    }
  }

  public void setFrequency(int frequency) {
    boolean wasPlaying =
      mAudioTrackPlayer != null && mAudioTrackPlayer.isPlaying();

    if (wasPlaying) {
      mAudioTrackPlayer.stop();
    }

    mCurrentFrequency = frequency;
    mAudioTrackPlayer = new AudioTrackPlayer(frequency, this);

    if (wasPlaying) {
      AudioDeviceInfo a2dpDevice = getA2dpAudioDevice();
      if (a2dpDevice == null) {
        Log.i(TAG, "No A2DP device found - cannot resume playback");
        updateNotification("Playback stopped - A2DP device required");
        return;
      }

      Log.i(TAG, "Routing to A2DP: " + a2dpDevice.getProductName());
      mAudioTrackPlayer.setPreferredOutputDevice(a2dpDevice);

      if (mCurrentZoneId >= 0) {
        mAudioTrackPlayer.setZoneId(mCurrentZoneId);
      }

      mAudioTrackPlayer.start();
      updateNotification(
        "Playing: " + frequency + " Hz → " + a2dpDevice.getProductName()
      );
    }
  }

  public void setZoneId(int zoneId) {
    if (mAudioTrackPlayer != null && mAudioTrackPlayer.isPlaying()) {
      mAudioTrackPlayer.stop();
    }

    mCurrentZoneId = zoneId;

    if (zoneId >= 0) {
      AudioDeviceInfo a2dpDevice = getA2dpAudioDevice();
      if (a2dpDevice == null) {
        Log.i(
          TAG,
          "No A2DP device found - cannot start playback in zone " + zoneId
        );
        updateNotification("No audio - A2DP device required");
        return;
      }

      mAudioTrackPlayer = new AudioTrackPlayer(mCurrentFrequency, this);
      mAudioTrackPlayer.setZoneId(zoneId);

      Log.i(TAG, "Routing to A2DP: " + a2dpDevice.getProductName());
      mAudioTrackPlayer.setPreferredOutputDevice(a2dpDevice);

      mAudioTrackPlayer.start();
      updateNotification(
        "Playing: " +
          mCurrentFrequency +
          " Hz (Zone " +
          zoneId +
          ") → " +
          a2dpDevice.getProductName()
      );
    } else {
      updateNotification("Audio stopped");
    }
  }

  private AudioDeviceInfo getOutputDeviceForZone(int zoneId) {
    if (mCarAudioManager != null) {
      try {
        return mCarAudioManager.getOutputDeviceForUsage(zoneId, USAGE_MEDIA);
      } catch (Exception e) {
        Log.e(TAG, "Error getting zone device", e);
      }
    }
    return null;
  }

  private AudioDeviceInfo getA2dpAudioDevice() {
    if (mAudioManager == null) {
      return null;
    }

    try {
      AudioDeviceInfo[] audioDevices = mAudioManager.getDevices(
        AudioManager.GET_DEVICES_OUTPUTS
      );

      for (AudioDeviceInfo audioDevice : audioDevices) {
        if (audioDevice.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) {
          Log.i(TAG, "Found A2DP device: " + audioDevice.getProductName());
          return audioDevice;
        }
      }
    } catch (Exception e) {
      Log.e(TAG, "Error getting A2DP device", e);
    }

    return null;
  }

  @Override
  public void onDestroy() {
    if (mAudioTrackPlayer != null) {
      mAudioTrackPlayer.stop();
    }

    if (mAudioDeviceCallback != null && mAudioManager != null) {
      try {
        mAudioManager.unregisterAudioDeviceCallback(mAudioDeviceCallback);
      } catch (Exception e) {
        Log.w(TAG, "Error unregistering AudioDeviceCallback", e);
      }
      mAudioDeviceCallback = null;
    }

    unregisterCommandReceiver();
    super.onDestroy();
  }

  @Nullable
  @Override
  public IBinder onBind(Intent intent) {
    return null;
  }

  private void createNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      NotificationChannel channel = new NotificationChannel(
        CHANNEL_ID,
        "Audio Sine Service",
        NotificationManager.IMPORTANCE_LOW
      );
      channel.setDescription("Plays sine wave audio");

      NotificationManager manager = getSystemService(NotificationManager.class);
      if (manager != null) {
        manager.createNotificationChannel(channel);
      }
    }
  }

  private Notification createNotification(String contentText) {
    Notification.Builder builder;

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      builder = new Notification.Builder(this, CHANNEL_ID);
    } else {
      builder = new Notification.Builder(this);
    }

    return builder
      .setContentTitle("Audio Sine Service")
      .setContentText(contentText)
      .setSmallIcon(android.R.drawable.ic_media_play)
      .build();
  }

  private void updateNotification(String contentText) {
    NotificationManager manager = getSystemService(NotificationManager.class);
    if (manager != null) {
      manager.notify(NOTIFICATION_ID, createNotification(contentText));
    }
  }

  private void registerCommandReceiver() {
    if (mCommandReceiver == null) {
      mCommandReceiver = new AudioCommandReceiver();
      IntentFilter filter = new IntentFilter();
      filter.addAction("com.example.audiosineservice.PLAY_AUDIO");
      filter.addAction("com.example.audiosineservice.STOP_AUDIO");
      filter.addAction("com.example.audiosineservice.SET_FREQUENCY");
      filter.addAction("com.example.audiosineservice.SET_ZONE");

      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        registerReceiver(mCommandReceiver, filter, Context.RECEIVER_EXPORTED);
      } else {
        registerReceiver(mCommandReceiver, filter);
      }
    }
  }

  private void unregisterCommandReceiver() {
    if (mCommandReceiver != null) {
      try {
        unregisterReceiver(mCommandReceiver);
      } catch (IllegalArgumentException e) {
        Log.w(TAG, "Receiver was not registered: " + e.getMessage());
      }
      mCommandReceiver = null;
    }
  }
}
