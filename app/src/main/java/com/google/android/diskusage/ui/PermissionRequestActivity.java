/*
 * DiskUsage - displays sdcard usage on android.
 * Copyright (C) 2008 Ivan Volosyuk
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU General Public License
 * as published by the Free Software Foundation; either version 2
 * of the License, or (at your option) any later version.

 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.

 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301, USA.
 */

package com.google.android.diskusage.ui;

import android.Manifest;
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
import splitties.toast.ToastKt;

/**
 * Makes sure the app can read the storage before {@link DiskUsage} starts,
 * and offers optional Usage access once.
 *
 * Storage access is mandatory:
 * <ul>
 *   <li>Android 11+: "All files access" (app-op), shown as an explanatory
 *       dialog with a shortcut to Settings.</li>
 *   <li>Android 6-10: the classic READ/WRITE_EXTERNAL_STORAGE runtime
 *       permissions, requested directly.</li>
 * </ul>
 *
 * Usage access is optional (exact per-app data sizes). Once storage access is
 * granted on an app-capable volume (Android 8+), a one-time dialog offers
 * "Open settings" or "Skip". Skipping is persisted, so users are never blocked
 * or prompted again. Usage access can also be granted later via
 * menu → Permissions.
 */
public class PermissionRequestActivity extends AppCompatActivity {
    private static final int DISKUSAGE_REQUEST_CODE = 10;
    private static final String PREFS_NAME = "permissions_prefs";
    private static final String KEY_USAGE_PROMPT_DISMISSED = "usage_prompt_dismissed";

    private boolean forwarded = false;
    private boolean hasApps = false;
    private boolean waitingForUsageSettings = false;
    private boolean legacyStoragePermissionLaunched = false;
    private boolean pausedSinceStorageRequest = false;
    private AlertDialog activeDialog = null;

    private final ActivityResultLauncher<String[]> legacyStoragePermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(),
                    result -> {
                        legacyStoragePermissionLaunched = false;
                        pausedSinceStorageRequest = false;
                        if (Permissions.hasStorageAccess(this)) {
                            checkNextPermissionOrForward();
                        } else {
                            ToastKt.toast(R.string.dialog_external_storage_access_error);
                            finish();
                        }
                    });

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
        if (forwarded || isFinishing()) return;

        if (Permissions.hasStorageAccess(this)) {
            if (waitingForUsageSettings) {
                waitingForUsageSettings = false;
                if (needsUsageAccessPrompt()) {
                    showUsageAccessDialog();
                    return;
                }
            }
            // Re-check instead of relying on the result callback: several ROMs
            // do not deliver it, or return the user to a different task.
            checkNextPermissionOrForward();
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (activeDialog == null || !activeDialog.isShowing()) {
                showAllFilesAccessDialog();
            }
        } else if (legacyStoragePermissionLaunched) {
            if (pausedSinceStorageRequest) {
                // Returned from the system permission dialog without a result
                // callback and without the permission: handle denial here.
                legacyStoragePermissionLaunched = false;
                pausedSinceStorageRequest = false;
                ToastKt.toast(R.string.dialog_external_storage_access_error);
                finish();
            }
        } else {
            checkNextPermissionOrForward();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (legacyStoragePermissionLaunched) {
            pausedSinceStorageRequest = true;
        }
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
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        return Permissions.shouldPromptUsageAccess(
                Build.VERSION.SDK_INT,
                hasApps,
                Permissions.hasUsageAccess(this),
                prefs.getBoolean(KEY_USAGE_PROMPT_DISMISSED, false)
        );
    }

    private void markUsagePromptDismissed() {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_USAGE_PROMPT_DISMISSED, true)
                .apply();
    }

    private void checkNextPermissionOrForward() {
        if (forwarded) return;

        if (!Permissions.hasStorageAccess(this)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (activeDialog == null || !activeDialog.isShowing()) {
                    showAllFilesAccessDialog();
                }
            } else if (!legacyStoragePermissionLaunched) {
                legacyStoragePermissionLaunched = true;
                requestLegacyStoragePermission();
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
                    Permissions.openAllFilesAccessSettings(this);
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

    private void requestLegacyStoragePermission() {
        legacyStoragePermissionLauncher.launch(new String[] {
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
        });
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
