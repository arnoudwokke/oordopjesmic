package nl.arnoud.oordopjesmic;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecordingConfiguration;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.service.quicksettings.TileService;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MicService extends Service {
    static final String MANUAL_ON = "manual_on";
    static final String MANUAL_OFF = "manual_off";
    static final String AUTO_ON = "auto_on";
    static final String AUTO_OFF = "auto_off";
    static final String STOP = "stop";

    static volatile boolean manual = false;  // handmatig aangezet
    static volatile boolean auto = false;    // wacht op opnames
    static volatile boolean active = false;  // headset is nu gekozen
    static volatile String status = "Verbind je oordopjes en kies een stand.";

    static volatile String lastRecording = "Nog geen opname gezien.";

    private static final int RATE = 16000;
    private static final long OFF_DELAY_MS = 2000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private AudioManager audio;
    private AudioTrack silence;
    private boolean recording = false;
    private PowerManager.WakeLock screen;

    private final Runnable stopRecording = () -> {
        recording = false;
        update();
    };

    private final AudioManager.AudioRecordingCallback callback = new AudioManager.AudioRecordingCallback() {
        @Override public void onRecordingConfigChanged(List<AudioRecordingConfiguration> configs) {
            onRecordings(configs);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        audio = getSystemService(AudioManager.class);
        // Verouderd, maar de enige manier om zonder eigen venster het scherm aan te houden
        screen = getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, "vmmic:opname");
        screen.setReferenceCounted(false);
        audio.registerAudioRecordingCallback(callback, handler);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(1, notification());
        String action = intent == null ? STOP : String.valueOf(intent.getAction());
        switch (action) {
            case MANUAL_ON:
                manual = true;
                onRecordings(audio.getActiveRecordingConfigurations());
                break;
            case MANUAL_OFF: manual = false; break;
            case AUTO_ON:
                auto = true;
                status = "Automatisch: wacht op een opname.";
                onRecordings(audio.getActiveRecordingConfigurations());
                break;
            case AUTO_OFF: auto = false; recording = false; break;
            default: manual = false; auto = false; recording = false;
        }
        update();
        return START_NOT_STICKY;
    }

    /** Android vertelt niet welke app opneemt, alleen dat er wordt opgenomen. */
    private void onRecordings(List<AudioRecordingConfiguration> configs) {
        boolean found = false;
        for (AudioRecordingConfiguration c : configs) {
            int source = c.getClientAudioSource();
            int mode = audio.getMode();
            AudioDeviceInfo mic = c.getAudioDevice();
            lastRecording = "Laatste opname om " + new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date())
                    + ": bron " + source + ", stand " + mode + ", mic "
                    + (mic == null ? "onbekend"
                    : mic.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC ? "telefoon"
                    : mic.getProductName() + " (type " + mic.getType() + ")");
            // 1999 is de altijd luisterende "Hey Google"; tijdens gesprekken blijven we eraf
            if (source != 1999 && mode == AudioManager.MODE_NORMAL) found = true;
        }
        handler.removeCallbacks(stopRecording);
        if (found) {
            recording = true;
            update();
        } else if (recording) {
            // Even wachten: bij het omschakelen kan de opname kort wegvallen
            handler.postDelayed(stopRecording, OFF_DELAY_MS);
        }
    }

    private void update() {
        boolean want = manual || (auto && recording);
        if (want && !active) enable();
        else if (!want && active) disable();

        // Scherm niet laten uitvallen tijdens een opname (max. 15 minuten)
        if (recording && (manual || auto)) screen.acquire(15 * 60 * 1000L);
        else if (screen.isHeld()) screen.release();

        if (!manual && !auto) {
            if (!status.startsWith("Geen") && !status.startsWith("Android")) status = "Uit.";
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        } else {
            getSystemService(NotificationManager.class).notify(1, notification());
        }
        TileService.requestListeningState(this, new ComponentName(this, MicTile.class));
    }

    private void enable() {
        AudioDeviceInfo headset = findHeadset();
        if (headset == null || !audio.setCommunicationDevice(headset)) {
            status = headset == null
                    ? "Geen headset met microfoon gevonden."
                    : "Android weigerde " + headset.getProductName() + ".";
            manual = false;
            return;
        }
        // Bewust geen setMode(): WhatsApp ziet de gespreksstand als een telefoongesprek.
        // Android laat de gekozen headset los als de app geen gesprekaudio
        // afspeelt, dus spelen we doorlopend stilte af.
        playSilence();
        active = true;
        status = "Aan via " + headset.getProductName() + ".";
    }

    private void disable() {
        if (silence != null) silence.release();
        silence = null;
        audio.clearCommunicationDevice();
        active = false;
        status = auto ? "Automatisch: wacht op een opname." : "Uit.";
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
                "mic", "VM-Mic", NotificationManager.IMPORTANCE_LOW);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
        PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, MicService.class).setAction(STOP),
                PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, "mic")
                .setSmallIcon(R.drawable.ic_mic)
                .setContentTitle(active ? "VM-Mic: oordopjesmic aan" : "VM-Mic wacht op een opname")
                .setContentText("Tik om te stoppen")
                .setContentIntent(stop)
                .setOngoing(true)
                .build();
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(stopRecording);
        audio.unregisterAudioRecordingCallback(callback);
        if (active) disable();
        if (screen.isHeld()) screen.release();
        manual = false;
        auto = false;
        TileService.requestListeningState(this, new ComponentName(this, MicTile.class));
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
