package nl.arnoud.oordopjesmic;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.IBinder;

public class MicService extends Service {
    static volatile boolean running = false;
    static volatile String status = "Verbind je oordopjes en tik op de knop.";

    private static final String STOP = "stop";
    private static final int RATE = 16000;
    private AudioManager audio;
    private AudioTrack silence;

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(1, notification());
        if (running) return START_NOT_STICKY;

        audio = getSystemService(AudioManager.class);

        // Bewust geen setMode(): WhatsApp ziet de gespreksstand als een telefoongesprek
        // en weigert dan spraakberichten op te nemen.
        AudioDeviceInfo headset = findHeadset();
        if (headset == null || !audio.setCommunicationDevice(headset)) {
            status = headset == null
                    ? "Geen headset met microfoon gevonden."
                    : "Android weigerde " + headset.getProductName() + ".";
            stopSelf();
            return START_NOT_STICKY;
        }

        // Android laat de gekozen headset los als de app geen gesprekaudio
        // afspeelt, dus spelen we doorlopend stilte af.
        playSilence();
        running = true;
        status = "Aan via " + headset.getProductName() + ". Neem nu op in WhatsApp.";
        return START_NOT_STICKY;
    }

    private AudioDeviceInfo findHeadset() {
        for (AudioDeviceInfo d : audio.getAvailableCommunicationDevices()) {
            int type = d.getType();
            if (type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                    || type == AudioDeviceInfo.TYPE_BLE_HEADSET
                    || type == AudioDeviceInfo.TYPE_WIRED_HEADSET
                    || type == AudioDeviceInfo.TYPE_USB_HEADSET) {
                return d;
            }
        }
        return null;
    }

    private void playSilence() {
        short[] samples = new short[RATE];
        silence = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(samples.length * 2)
                .build();
        silence.write(samples, 0, samples.length);
        silence.setLoopPoints(0, samples.length, -1);
        silence.play();
    }

    private Notification notification() {
        NotificationChannel channel = new NotificationChannel(
                "mic", "Oordopjesmic", NotificationManager.IMPORTANCE_LOW);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
        PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, MicService.class).setAction(STOP),
                PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, "mic")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Oordopjesmic staat aan")
                .setContentText("Tik om uit te zetten")
                .setContentIntent(stop)
                .setOngoing(true)
                .build();
    }

    @Override public void onDestroy() {
        if (silence != null) silence.release();
        if (audio != null) {
            audio.clearCommunicationDevice();
        }
        if (running) status = "Uit.";
        running = false;
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
