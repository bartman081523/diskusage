package com.google.android.diskusage.ui;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.diskusage.R;
import com.google.android.diskusage.databinding.ActivityCommonBinding;
import com.google.android.diskusage.filesystem.mnt.MountPoint;
import com.google.android.diskusage.ui.common.EdgeToEdge;
import com.google.android.diskusage.ui.common.Permissions;

public class PermissionRequestActivity extends AppCompatActivity {
    private static final int DISKUSAGE_REQUEST_CODE = 10;
    private static final String PREFS_NAME = "permissions_prefs";
    private static final String KEY_USAGE_PROMPT_DISMISSED = "usage_prompt_dismissed";

    private boolean forwarded = false;
    private boolean hasApps = false;
    private boolean waitingForUsageSettings = false;
    private AlertDialog activeDialog = null;

    private final ActivityResultLauncher<String[]> legacyStoragePermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(),
                    result -> checkNextPermissionOrForward());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        ActivityCommonBinding binding = ActivityCommonBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        EdgeToEdge.applyInsets(binding.getRoot());

        Intent i = getIntent();
        final String key = i.getStringExtra(DiskUsage.KEY_KEY);
        if (key == null) {
            finish();
            return;
        }
        MountPoint mountPoint = MountPoint.getForKey(this, key);
        if (mountPoint == null) {
            finish();
            return;
        }
        hasApps = mountPoint.hasApps();

        checkNextPermissionOrForward();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (forwarded) return;

        if (!Permissions.hasAllFilesAccess()) {
            if (activeDialog == null || !activeDialog.isShowing()) {
                showAllFilesAccessDialog();
            }
            return;
        }

        if (waitingForUsageSettings) {
            waitingForUsageSettings = false;
            if (needsUsageAccessPrompt()) {
                showUsageAccessDialog();
                return;
            }
        }

        checkNextPermissionOrForward();
    }

    @Override
    protected void onDestroy() {
        dismissActiveDialog();
        super.onDestroy();
    }

    private void dismissActiveDialog() {
        if (activeDialog != null && activeDialog.isShowing()) {
            activeDialog.dismiss();
        }
        activeDialog = null;
    }

    private boolean needsUsageAccessPrompt() {
        if (!hasApps || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return false;
        }
        if (Permissions.hasUsageAccess(this)) {
            return false;
        }
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        return !prefs.getBoolean(KEY_USAGE_PROMPT_DISMISSED, false);
    }

    private void markUsagePromptDismissed() {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_USAGE_PROMPT_DISMISSED, true)
                .apply();
    }

    private void checkNextPermissionOrForward() {
        if (forwarded) return;

        if (!Permissions.hasAllFilesAccess()) {
            if (activeDialog == null || !activeDialog.isShowing()) {
                showAllFilesAccessDialog();
            }
            return;
        }

        if (needsUsageAccessPrompt()) {
            if (activeDialog == null || !activeDialog.isShowing()) {
                showUsageAccessDialog();
            }
            return;
        }

        dismissActiveDialog();
        forwardToDiskUsage();
    }

    private void showAllFilesAccessDialog() {
        dismissActiveDialog();
        activeDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.dialog_all_files_access_title)
                .setMessage(R.string.dialog_all_files_access_desc)
                .setPositiveButton(R.string.button_open_settings, (dialog, which) -> {
                    activeDialog = null;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        Permissions.openAllFilesAccessSettings(this);
                    } else {
                        legacyStoragePermissionLauncher.launch(new String[] {
                                android.Manifest.permission.READ_EXTERNAL_STORAGE,
                                android.Manifest.permission.WRITE_EXTERNAL_STORAGE
                        });
                    }
                })
                .setNegativeButton(android.R.string.cancel, (dialog, which) -> finish())
                .setOnCancelListener(dialog -> finish())
                .show();
    }

    private void showUsageAccessDialog() {
        dismissActiveDialog();
        activeDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.dialog_usage_access_title)
                .setMessage(R.string.dialog_usage_access_optional_desc)
                .setPositiveButton(R.string.button_open_settings, (dialog, which) -> {
                    activeDialog = null;
                    waitingForUsageSettings = true;
                    Permissions.openUsageAccessSettings(this);
                })
                .setNegativeButton(R.string.button_skip, (dialog, which) -> {
                    activeDialog = null;
                    markUsagePromptDismissed();
                    forwardToDiskUsage();
                })
                .setOnCancelListener(dialog -> {
                    activeDialog = null;
                    markUsagePromptDismissed();
                    forwardToDiskUsage();
                })
                .show();
    }

    public void forwardToDiskUsage() {
        if (forwarded) return;
        forwarded = true;
        dismissActiveDialog();
        Intent input = getIntent();
        Intent diskusage = new Intent(this, DiskUsage.class);
        diskusage.putExtra(DiskUsage.KEY_KEY, input.getStringExtra(DiskUsage.KEY_KEY));
        diskusage.putExtra(DiskUsage.STATE_KEY, input.getBundleExtra(DiskUsage.STATE_KEY));
        startActivityForResult(diskusage, DISKUSAGE_REQUEST_CODE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == DISKUSAGE_REQUEST_CODE) {
            setResult(0, data);
            finish();
        }
    }
}