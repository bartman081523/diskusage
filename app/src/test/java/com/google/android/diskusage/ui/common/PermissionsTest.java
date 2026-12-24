package com.google.android.diskusage.ui.common;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PermissionsTest {

  @Test
  public void legacyStoragePermissionRequiredOnAndroid6To10() {
    assertFalse(Permissions.requiresLegacyStoragePermission(21));
    assertTrue(Permissions.requiresLegacyStoragePermission(23));
    assertTrue(Permissions.requiresLegacyStoragePermission(28));
    assertTrue(Permissions.requiresLegacyStoragePermission(29));
    assertFalse(Permissions.requiresLegacyStoragePermission(30));
  }

  @Test
  public void storageAccessUsesLegacyPermissionBelowAndroid11() {
    // Android 9 (API 28): hasAllFilesAccess() is true, but read must be granted.
    assertFalse(Permissions.hasStorageAccess(28, true, false));
    assertTrue(Permissions.hasStorageAccess(28, true, true));
    // Android 10 (API 29)
    assertFalse(Permissions.hasStorageAccess(29, true, false));
    assertTrue(Permissions.hasStorageAccess(29, true, true));
  }

  @Test
  public void storageAccessUsesAllFilesAccessOnAndroid11Plus() {
    assertTrue(Permissions.hasStorageAccess(30, true, false));
    assertFalse(Permissions.hasStorageAccess(30, false, true));
  }

  @Test
  public void storageAccessIsAlwaysTrueBelowAndroid6() {
    assertTrue(Permissions.hasStorageAccess(21, false, false));
  }

  @Test
  public void usageAccessPromptOnlyOnOreoPlusWithAppsAndMissingAndNotDismissed() {
    // Android 9 fresh install: prompt.
    assertTrue(Permissions.shouldPromptUsageAccess(28, true, false, false));
    // Already granted -> no prompt.
    assertFalse(Permissions.shouldPromptUsageAccess(28, true, true, false));
    // Previously skipped -> no prompt.
    assertFalse(Permissions.shouldPromptUsageAccess(28, true, false, true));
    // Volume without apps -> no prompt.
    assertFalse(Permissions.shouldPromptUsageAccess(28, false, false, false));
    // Android 7 (API 25) -> no prompt.
    assertFalse(Permissions.shouldPromptUsageAccess(25, true, false, false));
    // Android 8 (API 26) -> prompt.
    assertTrue(Permissions.shouldPromptUsageAccess(26, true, false, false));
  }
}
