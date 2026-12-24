package com.google.android.diskusage.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class FolderViewHelperTest {

  private static final String PRIMARY = "/storage/emulated/0";

  @Test
  public void documentUriSafeOnAndroid10AndAboveOnly() {
    assertFalse(FolderViewHelper.documentsDocumentUriIsSafe(24));
    assertFalse(FolderViewHelper.documentsDocumentUriIsSafe(28));
    assertTrue(FolderViewHelper.documentsDocumentUriIsSafe(29));
    assertTrue(FolderViewHelper.documentsDocumentUriIsSafe(37));
  }

  @Test
  public void prefersSamsungMyFilesOnAffectedVersions() {
    assertTrue(FolderViewHelper.preferSamsungMyFiles(24));
    assertTrue(FolderViewHelper.preferSamsungMyFiles(28));
    assertFalse(FolderViewHelper.preferSamsungMyFiles(29));
  }

  @Test
  public void buildsDocumentIdForPrimaryStorage() {
    assertEquals("primary:", FolderViewHelper.buildDocumentId(PRIMARY, PRIMARY));
    assertEquals("primary:WhatsApp/.Shared",
        FolderViewHelper.buildDocumentId("/storage/emulated/0/WhatsApp/.Shared", PRIMARY));
    assertEquals("primary:Download",
        FolderViewHelper.buildDocumentId("/storage/emulated/0/Download", PRIMARY));
  }

  @Test
  public void buildsDocumentIdForRemovableVolume() {
    assertEquals("47ED-0DCE:Download",
        FolderViewHelper.buildDocumentId("/storage/47ED-0DCE/Download", PRIMARY));
    assertEquals("47ED-0DCE:",
        FolderViewHelper.buildDocumentId("/storage/47ED-0DCE", PRIMARY));
  }

  @Test
  public void rejectsUnsupportedPaths() {
    assertNull(FolderViewHelper.buildDocumentId(null, PRIMARY));
    assertNull(FolderViewHelper.buildDocumentId("/storage/emulated/0", null));
    assertNull(FolderViewHelper.buildDocumentId("/data/user/0", PRIMARY));
    assertNull(FolderViewHelper.buildDocumentId("/storage/self/primary/Download", PRIMARY));
  }

  @Test
  public void buildsRootIdForVolumes() {
    assertEquals("primary", FolderViewHelper.buildRootId(PRIMARY, PRIMARY));
    assertEquals("primary",
        FolderViewHelper.buildRootId("/storage/emulated/0/WhatsApp/.Shared", PRIMARY));
    assertEquals("47ED-0DCE",
        FolderViewHelper.buildRootId("/storage/47ED-0DCE/Download", PRIMARY));
    assertNull(FolderViewHelper.buildRootId("/data/user/0", PRIMARY));
  }
}
