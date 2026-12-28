package com.google.android.diskusage.filesystem;

import android.content.pm.ApplicationInfo;

/**
 * Pure-Java rules deciding which installed apps belong to a scanned storage
 * volume and how their code size is accounted for.
 *
 * <p>Android moves apps to an external SD card in two ways:
 * <ul>
 *   <li><b>Legacy App2SD / {@code /mnt/asec}</b>: {@code FLAG_EXTERNAL_STORAGE}
 *       is set and the APK lives in {@code /mnt/asec/...} (backed by
 *       {@code .android_secure} on the portable SD card), while app data stays
 *       on internal storage ({@code /data/user/0/...}).</li>
 *   <li><b>Adoptable storage</b> (API 23+): the app's {@code storageUuid}
 *       matches the adopted volume's UUID, and code + data + cache all live on
 *       that volume.</li>
 * </ul>
 */
public final class AppStorageHelper {

  private static final String ASEC_PREFIX = "/mnt/asec/";

  private AppStorageHelper() {
  }

  /**
   * Returns true when the app's APK resides on a portable SD card via
   * {@code /mnt/asec} (legacy App2SD, still used on Android 9 OEM ROMs such
   * as Samsung One UI).
   */
  public static boolean isExternalAsecApp(int flags, String sourceDir) {
    if ((flags & ApplicationInfo.FLAG_EXTERNAL_STORAGE) != 0) {
      return true;
    }
    return sourceDir != null && sourceDir.startsWith(ASEC_PREFIX);
  }

  /**
   * Whether an app should be listed under {@code Apps} on the given volume.
   *
   * @param primaryVolume     true for internal shared storage
   * @param adoptableVolume   true when the volume is formatted as adoptable
   *                          internal storage with its own UUID
   * @param matchesVolumeUuid true when the app's {@code storageUuid} equals
   *                          this volume's UUID (always true on primary for
   *                          {@code UUID_DEFAULT} apps)
   * @param isExternalAsec    true for {@code /mnt/asec} apps
   * @param allowAsecApps     true on the removable SD card that hosts
   *                          {@code .android_secure}
   */
  public static boolean shouldIncludeAppOnVolume(
      boolean primaryVolume,
      boolean adoptableVolume,
      boolean matchesVolumeUuid,
      boolean isExternalAsec,
      boolean allowAsecApps) {
    if (primaryVolume) {
      return matchesVolumeUuid;
    }
    if (adoptableVolume) {
      return matchesVolumeUuid;
    }
    return allowAsecApps && isExternalAsec;
  }

  /**
   * Computes the APK/code byte size attributable to the scanned volume.
   */
  public static long computeCodeBytesForVolume(
      boolean primaryVolume,
      boolean adoptableVolume,
      boolean isExternalAsec,
      long statsAppBytes,
      long apkFileBytes) {
    if (primaryVolume) {
      // On primary storage, /mnt/asec APKs physically reside on the SD card,
      // while data & cache still live on /data.
      if (isExternalAsec) {
        return 0;
      }
      return Math.max(apkFileBytes, statsAppBytes);
    }
    if (adoptableVolume) {
      return Math.max(apkFileBytes, statsAppBytes);
    }
    return isExternalAsec ? Math.max(apkFileBytes, 0) : 0;
  }
}
