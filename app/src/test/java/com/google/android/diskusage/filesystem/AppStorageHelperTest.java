package com.google.android.diskusage.filesystem;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.pm.ApplicationInfo;
import org.junit.Test;

public class AppStorageHelperTest {

  @Test
  public void detectsExternalAsecAppByFlagOrPath() {
    assertTrue(AppStorageHelper.isExternalAsecApp(ApplicationInfo.FLAG_EXTERNAL_STORAGE,
        "/data/app/pkg/base.apk"));
    assertTrue(AppStorageHelper.isExternalAsecApp(0, "/mnt/asec/com.whatsapp-1/base.apk"));
    assertFalse(AppStorageHelper.isExternalAsecApp(0, "/data/app/com.whatsapp-1/base.apk"));
    assertFalse(AppStorageHelper.isExternalAsecApp(0, null));
  }

  @Test
  public void primaryVolumeIncludesDefaultUuidAppsAndZerosExternalApk() {
    assertTrue(AppStorageHelper.shouldIncludeAppOnVolume(true, false, true, false, false));
    assertTrue(AppStorageHelper.shouldIncludeAppOnVolume(true, false, true, true, false));
    assertFalse(AppStorageHelper.shouldIncludeAppOnVolume(true, false, false, false, false));

    assertEquals(120_000L, AppStorageHelper.computeCodeBytesForVolume(
        true, false, false, 120_000L, 100_000L));
    assertEquals(0L, AppStorageHelper.computeCodeBytesForVolume(
        true, false, true, 120_000L, 100_000L));
  }

  @Test
  public void portableSdCardIncludesOnlyExternalAsecAppsWithApkSize() {
    assertTrue(AppStorageHelper.shouldIncludeAppOnVolume(false, false, false, true, true));
    assertFalse(AppStorageHelper.shouldIncludeAppOnVolume(false, false, false, false, true));
    assertFalse(AppStorageHelper.shouldIncludeAppOnVolume(false, false, false, true, false));

    assertEquals(99_000_000L, AppStorageHelper.computeCodeBytesForVolume(
        false, false, true, 0L, 99_000_000L));
    assertEquals(0L, AppStorageHelper.computeCodeBytesForVolume(
        false, false, false, 0L, 99_000_000L));
  }

  @Test
  public void adoptableVolumeMatchesByUuidAndKeepsStatsCodeBytes() {
    assertTrue(AppStorageHelper.shouldIncludeAppOnVolume(false, true, true, false, false));
    assertFalse(AppStorageHelper.shouldIncludeAppOnVolume(false, true, false, false, false));

    assertEquals(250_000L, AppStorageHelper.computeCodeBytesForVolume(
        false, true, false, 250_000L, 180_000L));
  }
}
