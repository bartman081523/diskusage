package com.google.android.diskusage.utils;

/**
 * Pure-Java helpers that decide how to open a folder in a file manager without
 * depending on Android APIs, so the version-dependent routing can be tested
 * in plain JVM unit tests.
 */
public final class FolderViewHelper {

  /**
   * Package of Samsung's bundled file manager ("Eigene Dateien" / MyFiles).
   * It accepts an explicit path via {@code LAUNCH_MY_FILES} and therefore
   * opens the exact folder on Samsung devices without touching DocumentsUI.
   */
  public static final String SAMSUNG_MYFILES_PACKAGE = "com.sec.android.app.myfiles";
  public static final String SAMSUNG_MYFILES_ACTION =
      "samsung.myfiles.intent.action.LAUNCH_MY_FILES";
  public static final String SAMSUNG_MYFILES_START_PATH_EXTRA =
      "samsung.myfiles.intent.extra.START_PATH";

  /**
   * The system DocumentsUI FilesActivity crashes on Android 7.1-9 (API 25-28)
   * when it is launched with a {@code content://.../document/...} URI and
   * {@code ACTION_VIEW}: {@code Metrics.sanitizeRoot} calls
   * {@code DocumentsContract.getRootId} on the document URI, which throws
   * {@code IllegalArgumentException: Invalid URI}. Android 10+ catches that
   * exception ({@code getRootIdSafely}), so the document URI is only safe from
   * API 29 onwards.
   */
  public static boolean documentsDocumentUriIsSafe(int sdkInt) {
    return sdkInt >= 29;
  }

  /**
   * Whether the Samsung MyFiles fallback should be attempted first. This is
   * only needed on the affected Android versions; on Android 10+ the documents
   * provider URI is used directly.
   */
  public static boolean preferSamsungMyFiles(int sdkInt) {
    return sdkInt <= 28;
  }

  /**
   * Returns the document ID for the externalstorage provider for the given
   * absolute path, or {@code null} if the path is not on a supported shared
   * storage volume. Mirrors the previous rules:
   * <ul>
   *   <li>{@code <primary>/...} → {@code primary:<relative>}</li>
   *   <li>{@code /storage/<vol>/...} (not {@code emulated}/{@code self}) →
   *       {@code <vol>:<relative>}</li>
   * </ul>
   */
  public static String buildDocumentId(String path, String primaryPath) {
    if (path == null) return null;
    String docId = null;
    if (primaryPath != null) {
      if (path.equals(primaryPath)) {
        docId = "primary:";
      } else if (path.startsWith(primaryPath + "/")) {
        docId = "primary:" + path.substring(primaryPath.length() + 1);
      }
    }
    if (docId == null && path.startsWith("/storage/")) {
      // Removable / USB volume: /storage/<UUID>/<relative path>
      String[] parts = path.split("/", 4);
      if (parts.length >= 3 && parts[2].length() > 0 && !parts[2].equals("emulated")
          && !parts[2].equals("self")) {
        docId = parts[2] + ":" + (parts.length > 3 ? parts[3] : "");
      }
    }
    return docId;
  }

  /**
   * Builds a root URI document ID for the externalstorage provider, e.g.
   * {@code primary} or the removable volume UUID. Returns {@code null} for
   * paths outside the supported storage roots.
   */
  public static String buildRootId(String path, String primaryPath) {
    String docId = buildDocumentId(path, primaryPath);
    if (docId == null) return null;
    int colon = docId.indexOf(':');
    return colon > 0 ? docId.substring(0, colon) : null;
  }

  private FolderViewHelper() {
  }
}
