package com.google.android.diskusage.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class UpdateCheckerTest {

  @Test
  public void parsesTagNamesWithOptionalVPrefix() {
    assertEquals("5.0.6", UpdateChecker.parseVersionName("v5.0.6"));
    assertEquals("5.0.6", UpdateChecker.parseVersionName("5.0.6"));
    assertEquals("5.0.6", UpdateChecker.parseVersionName("v5.0.6-beta1"));
    assertEquals("5.10.0", UpdateChecker.parseVersionName(" V5.10.0 "));
    assertNull(UpdateChecker.parseVersionName(null));
    assertNull(UpdateChecker.parseVersionName(""));
    assertNull(UpdateChecker.parseVersionName("nightly"));
    assertNull(UpdateChecker.parseVersionName("v"));
    assertNull(UpdateChecker.parseVersionName("v5."));
  }

  @Test
  public void comparesVersionsNumerically() {
    assertTrue(UpdateChecker.compareVersions("5.0.6", "5.0.5") > 0);
    assertTrue(UpdateChecker.compareVersions("5.0.10", "5.0.9") > 0);
    assertTrue(UpdateChecker.compareVersions("5.1", "5.1.0") == 0);
    assertTrue(UpdateChecker.compareVersions("5.0.5", "5.0.6") < 0);
  }

  @Test
  public void detectsNewerVersionsOnly() {
    assertTrue(UpdateChecker.isNewerVersion("5.0.6", "5.0.7"));
    assertTrue(UpdateChecker.isNewerVersion("5.0.6", "v5.1.0"));
    assertTrue(UpdateChecker.isNewerVersion("5.0.9", "5.0.10"));
    assertTrue(UpdateChecker.isNewerVersion("5.0.5-debug", "5.0.6"));
    assertFalse(UpdateChecker.isNewerVersion("5.0.6", "5.0.6"));
    assertFalse(UpdateChecker.isNewerVersion("5.0.6", "5.0.5"));
    assertFalse(UpdateChecker.isNewerVersion("5.0.6", null));
  }

  @Test
  public void parsesLatestReleaseJsonAndSkipsDraftOrPrerelease() {
    String json = "{\"url\":\"https://api.github.com/repos/bartman081523/diskusage/releases/1\","
        + "\"html_url\":\"https://github.com/bartman081523/diskusage/releases/tag/v5.0.7\","
        + "\"tag_name\":\"v5.0.7\",\"draft\":false,\"prerelease\":false,"
        + "\"author\":{\"login\":\"bot\",\"html_url\":\"https://github.com/bot\"}}";
    UpdateChecker.ReleaseInfo info = UpdateChecker.parseLatestRelease(json);
    assertNotNull(info);
    assertEquals("v5.0.7", info.getTagName());
    assertEquals("5.0.7", info.getVersionName());

    assertNull(UpdateChecker.parseLatestRelease(
        "{\"tag_name\":\"v5.0.7\",\"draft\":true,\"prerelease\":false}"));
    assertNull(UpdateChecker.parseLatestRelease(
        "{\"tag_name\":\"v5.0.7\",\"draft\":false,\"prerelease\":true}"));
    assertNull(UpdateChecker.parseLatestRelease(
        "{\"tag_name\":\"nightly\",\"draft\":false,\"prerelease\":false}"));
    assertNull(UpdateChecker.parseLatestRelease("not json"));
    assertNull(UpdateChecker.parseLatestRelease(null));
  }
}
