/*
 * DiskUsage - displays sdcard usage on android.
 * Copyright (C) 2008-2011 Ivan Volosyuk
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

package com.google.android.diskusage.filesystem;

import android.app.usage.StorageStats;
import android.app.usage.StorageStatsManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.storage.StorageManager;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import com.google.android.diskusage.filesystem.entity.FileSystemEntry;
import com.google.android.diskusage.filesystem.entity.FileSystemPackage;
import com.google.android.diskusage.filesystem.mnt.MountPoint;
import com.google.android.diskusage.ui.DiskUsage;
import com.google.android.diskusage.ui.common.ScanProgressDialog;
import timber.log.Timber;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Collects the storage footprint of every installed application for a given
 * {@link MountPoint}.
 *
 * <p>Historically this used {@code UsageStatsManager.queryUsageStats()} which
 * only returns applications the user interacted with recently. On modern
 * Android that made most applications disappear from the graph. The package
 * manager is the correct source; {@link StorageStatsManager} (API 26+) then
 * provides accurate code/data/cache sizes. If the usage-access app-op has not
 * been granted, the loader degrades gracefully to the APK size on disk instead
 * of dropping the application entirely.
 *
 * <p>Apps moved to an external SD card (via legacy {@code /mnt/asec} /
 * {@code FLAG_EXTERNAL_STORAGE} or adoptable storage) are also accounted for
 * on the SD card volume instead of silently disappearing.
 */
public class Apps2SDLoader {

  private final DiskUsage diskUsage;
  @Nullable
  private final MountPoint mountPoint;
  private CharSequence lastAppName = "";
  private boolean switchToSecondary = true;
  private int numLoadedPackages = 0;

  public Apps2SDLoader(DiskUsage activity) {
    this(activity, null);
  }

  public Apps2SDLoader(DiskUsage activity, @Nullable MountPoint mountPoint) {
    this.diskUsage = activity;
    this.mountPoint = mountPoint;
  }

  public FileSystemEntry[] load(final long blockSize) throws Throwable {
    final PackageManager packageManager = diskUsage.getApplicationContext().getPackageManager();
    final List<PackageInfo> packages;
    try {
      packages = packageManager.getInstalledPackages(0);
    } catch (Throwable t) {
      Timber.e(t, "load: cannot list installed packages");
      return new FileSystemEntry[0];
    }

    final boolean primaryVolume = mountPoint == null || mountPoint.hasApps();
    final UUID volumeUuid = resolveVolumeUuid();
    final boolean adoptableVolume =
        !primaryVolume && volumeUuid != null && !StorageManager.UUID_DEFAULT.equals(volumeUuid);
    final UUID targetStatsUuid = primaryVolume
        ? (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? StorageManager.UUID_DEFAULT : null)
        : (adoptableVolume ? volumeUuid : null);
    final boolean allowAsecApps = !primaryVolume && !adoptableVolume && isAsecHostVolume();

    if (!primaryVolume && !adoptableVolume && !allowAsecApps) {
      return new FileSystemEntry[0];
    }

    final Handler handler = diskUsage.handler;
    final int total = packages.size();
    Runnable progressUpdater = new Runnable() {
      @Override
      public void run() {
        ScanProgressDialog dialog = diskUsage.getPersistantState().loading;
        if (dialog != null) {
          if (switchToSecondary) {
            dialog.switchToSecondary();
            switchToSecondary = false;
          }
          dialog.setMax(total);
          final CharSequence appName;
          synchronized (Apps2SDLoader.this) {
            appName = lastAppName;
          }
          dialog.setProgress(numLoadedPackages, appName);
        }
        handler.postDelayed(this, 50);
      }
    };
    handler.post(progressUpdater);

    final ArrayList<FileSystemEntry> entries = new ArrayList<>(total);
    boolean statsAccessDenied = false;

    try {
      for (PackageInfo info : packages) {
        ApplicationInfo metadata = info.applicationInfo;
        if (metadata == null) continue;
        String pkg = info.packageName;
        if (pkg == null) continue;

        final boolean isExternalAsec =
            AppStorageHelper.isExternalAsecApp(metadata.flags, metadata.sourceDir);
        final boolean matchesVolumeUuid = matchesVolumeUuid(metadata, targetStatsUuid, primaryVolume);

        if (!AppStorageHelper.shouldIncludeAppOnVolume(
            primaryVolume, adoptableVolume, matchesVolumeUuid, isExternalAsec, allowAsecApps)) {
          continue;
        }

        final String appName;
        try {
          appName = metadata.loadLabel(packageManager).toString();
        } catch (Throwable t) {
          continue;
        }
        synchronized (this) {
          lastAppName = appName;
        }

        long apkFileBytes = apkSizeOf(metadata);
        long statsAppBytes = 0;
        long dataBytes = 0;
        long cacheBytes = 0;
        boolean usedStorageStats = false;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            && !statsAccessDenied
            && targetStatsUuid != null) {
          try {
            long[] stats = queryStorageStats(targetStatsUuid, pkg, apkFileBytes);
            statsAppBytes = stats[0];
            dataBytes = stats[1];
            cacheBytes = stats[2];
            usedStorageStats = true;
            if (numLoadedPackages == 0) {
              Timber.d("load: storage stats available, first app %s -> apk=%s data=%s cache=%s",
                  pkg, statsAppBytes, dataBytes, cacheBytes);
            }
          } catch (SecurityException e) {
            // Usage access not granted: keep listing apps, only sizes degrade.
            statsAccessDenied = true;
            Timber.w("load: no usage access, falling back to APK sizes");
          } catch (Throwable t) {
            Timber.d(t, "load: no storage stats for %s", pkg);
          }
        }

        long codeBytes = AppStorageHelper.computeCodeBytesForVolume(
            primaryVolume, adoptableVolume, isExternalAsec, statsAppBytes, apkFileBytes);

        if (!primaryVolume && !adoptableVolume) {
          // Legacy /mnt/asec apps keep their internal data on /data; any
          // SD-card Android/data or OBB folders are attached by moveAppData().
          dataBytes = 0;
          cacheBytes = 0;
        }

        if (codeBytes + dataBytes + cacheBytes <= 0) {
          numLoadedPackages++;
          continue;
        }

        boolean codeIncludesObb = usedStorageStats && codeBytes > 0;
        FileSystemPackage p = new FileSystemPackage(
            appName, pkg, codeBytes, dataBytes, cacheBytes, metadata.flags, codeIncludesObb);
        p.applyFilter(blockSize);
        entries.add(p);
        numLoadedPackages++;
      }
    } finally {
      handler.removeCallbacks(progressUpdater);
    }

    FileSystemEntry[] result = entries.toArray(new FileSystemEntry[0]);
    Arrays.sort(result, FileSystemEntry.COMPARE);
    return result;
  }

  @Nullable
  private UUID resolveVolumeUuid() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || mountPoint == null) {
      return null;
    }
    StorageManager sm = (StorageManager) diskUsage.getSystemService(Context.STORAGE_SERVICE);
    if (sm == null) return null;
    try {
      return sm.getUuidForPath(new File(mountPoint.getRoot()));
    } catch (Throwable t) {
      // Expected for portable FAT32/exFAT SD cards (they have no adoptable UUID).
      return null;
    }
  }

  private boolean isAsecHostVolume() {
    if (mountPoint == null || mountPoint.hasApps()) return false;
    if (new File(mountPoint.getRoot(), ".android_secure").exists()) {
      return true;
    }
    // Fallback if .android_secure is hidden by SELinux: pick the first removable
    // volume unless another non-primary volume visibly hosts .android_secure.
    MountPoint firstRemovable = null;
    for (MountPoint mp : MountPoint.getMountPoints(diskUsage)) {
      if (mp.hasApps()) continue;
      if (new File(mp.getRoot(), ".android_secure").exists()) {
        return mp.getRoot().equals(mountPoint.getRoot());
      }
      if (firstRemovable == null && mp.isRemovable()) {
        firstRemovable = mp;
      }
    }
    return firstRemovable != null && firstRemovable.getRoot().equals(mountPoint.getRoot());
  }

  private static boolean matchesVolumeUuid(
      @NonNull ApplicationInfo info, @Nullable UUID targetUuid, boolean primaryVolume) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
      return primaryVolume;
    }
    if (targetUuid == null) {
      return false;
    }
    UUID appUuid = info.storageUuid != null ? info.storageUuid : StorageManager.UUID_DEFAULT;
    return targetUuid.equals(appUuid);
  }

  /** @return {appBytes, dataBytes, cacheBytes} */
  @RequiresApi(Build.VERSION_CODES.O)
  private long[] queryStorageStats(@NonNull UUID storageUuid, String pkg, long apkBytes)
      throws Exception {
    StorageStatsManager manager =
        (StorageStatsManager) diskUsage.getSystemService(Context.STORAGE_STATS_SERVICE);
    if (manager == null) return new long[] {apkBytes, 0, 0};
    StorageStats stats = manager.queryStatsForPackage(
        storageUuid, pkg, android.os.Process.myUserHandle());
    return new long[] {
        Math.max(apkBytes, stats.getAppBytes()),
        stats.getDataBytes(),
        stats.getCacheBytes()
    };
  }

  private static long apkSizeOf(@NonNull ApplicationInfo info) {
    long size = 0;
    if (info.sourceDir != null) size += new File(info.sourceDir).length();
    if (info.splitSourceDirs != null) {
      for (String split : info.splitSourceDirs) {
        if (split != null) size += new File(split).length();
      }
    }
    return Math.max(size, 0);
  }
}
