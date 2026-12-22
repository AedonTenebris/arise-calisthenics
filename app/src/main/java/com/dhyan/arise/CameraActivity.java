package com.dhyan.arise;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.AudioManager;
import android.media.Image;
import android.media.ToneGenerator;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.pose.Pose;
import com.google.mlkit.vision.pose.PoseDetection;
import com.google.mlkit.vision.pose.PoseDetector;
import com.google.mlkit.vision.pose.PoseLandmark;
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions;

/** Counts squats, push-ups, glute bridges and plank seconds. Frames never leave the phone. */
public class CameraActivity extends AppCompatActivity {

    private String slot, type;
    private int target;
    private int count = 0;
    private boolean down = false;
    private int seenFrames = 0;
    private long lastRep = 0, lastFrame = 0, plankMs = 0;
    private boolean useFront = true;

    private PreviewView preview;
    private TextView countText, statusText;
    private PoseDetector detector;
    private ProcessCameraProvider provider;
    private ToneGenerator tone;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        slot = getIntent().getStringExtra("slot");
        type = getIntent().getStringExtra("type");
        target = getIntent().getIntExtra("target", 0);

        FrameLayout root = new FrameLayout(this);
        preview = new PreviewView(this);
        preview.setScaleType(PreviewView.ScaleType.FIT_CENTER);
        root.addView(preview);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setGravity(Gravity.CENTER_HORIZONTAL);
        top.setBackgroundColor(0x99000000);
        top.setPadding(24, 24, 24, 24);
        TextView title = text(18, getIntent().getStringExtra("name"));
        countText = text(64, "");
        statusText = text(16, "Place the phone so your whole body is visible from the side.");
        top.addView(title);
        top.addView(countText);
        top.addView(statusText);
        root.addView(top, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setPadding(24, 24, 24, 48);
        Button flip = new Button(this);
        flip.setText("Flip camera");
        flip.setOnClickListener(v -> {
            useFront = !useFront;
            bindCamera();
        });
        Button done = new Button(this);
        done.setText("Done");
        done.setOnClickListener(v -> finishWithResult());
        bottom.addView(flip, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        bottom.addView(done, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        root.addView(bottom, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        setContentView(root);
        showCount();

        detector = PoseDetection.getClient(new PoseDetectorOptions.Builder()
                .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
                .build());
        tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 90);

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera();
        } else {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.CAMERA}, 300);
        }
    }

    private TextView text(int size, String value) {
        TextView t = new TextView(this);
        t.setTextSize(size);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setText(value);
        return t;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != 300) return;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startCamera();
        } else {
            Toast.makeText(this, "Camera permission is needed to count reps.", Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            try {
                provider = future.get();
                bindCamera();
            } catch (Exception e) {
                statusText.setText("Could not open the camera.");
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void bindCamera() {
        if (provider == null) return;
        Preview p = new Preview.Builder().build();
        p.setSurfaceProvider(preview.getSurfaceProvider());
        ImageAnalysis analysis = new ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build();
        analysis.setAnalyzer(ContextCompat.getMainExecutor(this), this::analyze);
        try {
            provider.unbindAll();
            provider.bindToLifecycle(this,
                    useFront ? CameraSelector.DEFAULT_FRONT_CAMERA : CameraSelector.DEFAULT_BACK_CAMERA,
                    p, analysis);
        } catch (Exception e) {
            statusText.setText("That camera is not available. Tap Flip camera.");
        }
    }

    @androidx.camera.core.ExperimentalGetImage
    private void analyze(ImageProxy proxy) {
        Image image = proxy.getImage();
        if (image == null) {
            proxy.close();
            return;
        }
        InputImage input = InputImage.fromMediaImage(image, proxy.getImageInfo().getRotationDegrees());
        detector.process(input)
                .addOnSuccessListener(this::onPose)
                .addOnCompleteListener(task -> proxy.close());
    }

    private void onPose(Pose pose) {
        long now = SystemClock.elapsedRealtime();
        long elapsed = lastFrame == 0 ? 0 : Math.min(500, now - lastFrame);
        lastFrame = now;

        int[] joints;
        switch (type) {
            case "squat":
                joints = new int[]{PoseLandmark.LEFT_HIP, PoseLandmark.LEFT_KNEE, PoseLandmark.LEFT_ANKLE,
                        PoseLandmark.RIGHT_HIP, PoseLandmark.RIGHT_KNEE, PoseLandmark.RIGHT_ANKLE};
                break;
            case "pushup":
                joints = new int[]{PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_ELBOW, PoseLandmark.LEFT_WRIST,
                        PoseLandmark.RIGHT_SHOULDER, PoseLandmark.RIGHT_ELBOW, PoseLandmark.RIGHT_WRIST};
                break;
            case "bridge":
                joints = new int[]{PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_HIP, PoseLandmark.LEFT_KNEE,
                        PoseLandmark.RIGHT_SHOULDER, PoseLandmark.RIGHT_HIP, PoseLandmark.RIGHT_KNEE};
                break;
            default: // plank
                joints = new int[]{PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_HIP, PoseLandmark.LEFT_ANKLE,
                        PoseLandmark.RIGHT_SHOULDER, PoseLandmark.RIGHT_HIP, PoseLandmark.RIGHT_ANKLE};
        }

        // Use whichever side of the body the camera sees better
        int start = visibility(pose, joints, 0) >= visibility(pose, joints, 3) ? 0 : 3;
        if (visibility(pose, joints, start) < 0.6f) {
            seenFrames = 0;
            statusText.setText("I can't see you clearly. Step back and check the light.");
            return;
        }
        PoseLandmark a = pose.getPoseLandmark(joints[start]);
        PoseLandmark b = pose.getPoseLandmark(joints[start + 1]);
        PoseLandmark c = pose.getPoseLandmark(joints[start + 2]);
        double angle = angle(a, b, c);

        if (type.equals("plank")) {
            float dx = Math.abs(a.getPosition().x - c.getPosition().x);
            float dy = Math.abs(a.getPosition().y - c.getPosition().y);
            if (angle > 155 && dy < dx * 0.6f) {
                plankMs += elapsed;
                statusText.setText("Holding. Keep your body straight.");
                int seconds = (int) (plankMs / 1000);
                if (seconds > count) {
                    count = seconds;
                    showCount();
                    if (count == target) beep(true);
                }
            } else {
                statusText.setText("Get into a straight plank, side on to the camera.");
            }
            return;
        }

        boolean isDown, isUp;
        if (type.equals("squat")) {
            isDown = angle < 110;
            isUp = angle > 155;
        } else if (type.equals("pushup")) {
            isDown = angle < 100;
            isUp = angle > 150;
        } else { // bridge: hips on the floor is "down", hips raised is "up"
            isDown = angle < 140;
            isUp = angle > 160;
        }

        // A position must hold for 2 frames, so one bad frame can't add a rep
        boolean wanted = down ? isUp : isDown;
        seenFrames = wanted ? seenFrames + 1 : 0;
        statusText.setText(down ? "Good. Now come up." : (type.equals("bridge") ? "Lift your hips." : "Go down."));
        if (seenFrames < 2) return;
        seenFrames = 0;
        down = !down;
        if (!down && now - lastRep > 500) {
            lastRep = now;
            count++;
            showCount();
            beep(count == target);
        }
    }

    private static float visibility(Pose pose, int[] joints, int start) {
        float lowest = 1f;
        for (int i = start; i < start + 3; i++) {
            PoseLandmark mark = pose.getPoseLandmark(joints[i]);
            if (mark == null) return 0f;
            lowest = Math.min(lowest, mark.getInFrameLikelihood());
        }
        return lowest;
    }

    private static double angle(PoseLandmark a, PoseLandmark b, PoseLandmark c) {
        double deg = Math.toDegrees(
                Math.atan2(c.getPosition().y - b.getPosition().y, c.getPosition().x - b.getPosition().x)
                        - Math.atan2(a.getPosition().y - b.getPosition().y, a.getPosition().x - b.getPosition().x));
        deg = Math.abs(deg);
        return deg > 180 ? 360 - deg : deg;
    }

    private void showCount() {
        countText.setText(count + " / " + target + (type.equals("plank") ? " s" : ""));
    }

    private void beep(boolean reachedTarget) {
        tone.startTone(reachedTarget ? ToneGenerator.TONE_PROP_ACK : ToneGenerator.TONE_PROP_BEEP, 200);
    }

    private void finishWithResult() {
        Intent data = new Intent();
        data.putExtra("slot", slot);
        data.putExtra("count", count);
        setResult(RESULT_OK, data);
        finish();
    }

    @Override
    public void onBackPressed() {
        finishWithResult();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (detector != null) detector.close();
        if (tone != null) tone.release();
    }
}
