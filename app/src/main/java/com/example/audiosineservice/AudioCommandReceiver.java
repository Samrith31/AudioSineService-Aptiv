package com.example.audiosineservice;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

public class AudioCommandReceiver extends BroadcastReceiver {

  private static final String TAG = "AudioCommandReceiver";

  private static final String ACTION_PLAY_AUDIO =
    "com.example.audiosineservice.PLAY_AUDIO";
  private static final String ACTION_STOP_AUDIO =
    "com.example.audiosineservice.STOP_AUDIO";
  private static final String ACTION_SET_FREQUENCY =
    "com.example.audiosineservice.SET_FREQUENCY";
  private static final String ACTION_SET_ZONE =
    "com.example.audiosineservice.SET_ZONE";

  @Override
  public void onReceive(Context context, Intent intent) {
    String action = intent.getAction();
    Log.i(TAG, "Received command: " + action);

    if (action == null) {
      return;
    }

    Intent serviceIntent = new Intent(context, AudioSineService.class);

    switch (action) {
      case ACTION_PLAY_AUDIO:
        int playFrequency = intent.getIntExtra("frequency", 1000);
        serviceIntent.setAction("PLAY_AUDIO");
        serviceIntent.putExtra("frequency", playFrequency);
        break;
      case ACTION_STOP_AUDIO:
        serviceIntent.setAction("STOP_AUDIO");
        break;
      case ACTION_SET_FREQUENCY:
        int newFrequency = intent.getIntExtra("frequency", 1000);
        serviceIntent.setAction("SET_FREQUENCY");
        serviceIntent.putExtra("frequency", newFrequency);
        break;
      case ACTION_SET_ZONE:
        int zoneId = intent.getIntExtra("zoneId", -1);
        serviceIntent.setAction("SET_ZONE");
        serviceIntent.putExtra("zoneId", zoneId);
        break;
      default:
        return;
    }

    try {
      context.startService(serviceIntent);
    } catch (Exception e) {
      Log.e(TAG, "Failed to start service from broadcast", e);
    }
  }
}
