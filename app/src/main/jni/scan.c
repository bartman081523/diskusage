/*
 * Copyright (C) 2008-2011 Ivan Volosyuk
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU General Public License
 * as published by the Free Software Foundation; either version 2
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301, USA.
 */

/*
 * Fast directory tree scanner.
 *
 * The scanner serialises one entity per record:
 *
 *   'D' | name NUL | blocks NUL | bytes NUL      (directory)
 *   'F' | name NUL | blocks NUL | bytes NUL      (file)
 *   'D' | name NUL | "<No access>" | ...         (unreadable directory)
 *   'Z'                                          (end of directory listing)
 *
 *
 * Historically the code was compiled as a shared library that was executed as
 * a child process ("rename it to lib*.so so Android lets you exec it"). That
 * stopped working: the resulting ELF is a shared object without a startup
 * routine, so exec() crashes immediately on modern Android. The tree walk is
 * now always called through JNI, either inside the app or, for root mode, inside
 * an app_process started by su (see RootScanner.kt).
 */

#include <sys/types.h>
#include <sys/stat.h>
#include <errno.h>
#include <stdio.h>
#include <unistd.h>
#include <string.h>
#include <dirent.h>
#include <stdlib.h>
#include <jni.h>
#include <pthread.h>

#define MAX_OUTPUT_BYTES (128u * 1024u * 1024u)
/* Records are forwarded to Java once this many bytes accumulated. Streaming
   keeps memory flat and lets the UI show progress while the tree is walked. */
#define FLUSH_THRESHOLD (32u * 1024u)

static dev_t dev;
static const char sep = 0;

static char *out_buf;
static size_t out_len;
static size_t out_cap;
static int out_overflow;
static pthread_mutex_t out_lock = PTHREAD_MUTEX_INITIALIZER;

/* JNI sink used while a scan is running. Guarded by out_lock. */
static JNIEnv *sink_env;
static jobject sink_object;
static jmethodID sink_on_data;
static int sink_aborted;

/* Inodes of the directories visited so far, 0 = free slot. Only used when
   skip_bind_mounts is set. */
static int skip_bind_mounts;
static ino_t *seen_dirs;
static size_t seen_count;
static size_t seen_cap;

struct Entity {
  long long sizeInBlocks;
  long long sizeInBytes;
  const char *name;
  struct Entity *next;
  char isdir;
};

void scan_dir(const char *path, struct Entity *entity);

static const char *getName(const char *path) {
  const char *slash = strrchr(path, '/');
  return slash ? slash + 1 : path;
}

/* Defined below; forwards the current buffer to the Java sink. */
static void flush_output(void);

static int out_reserve(size_t extra) {
  if (out_overflow || sink_aborted) return -1;
  if (out_len + extra > MAX_OUTPUT_BYTES) {
    out_overflow = 1;
    return -1;
  }
  if (out_len + extra <= out_cap) return 0;
  size_t new_cap = out_cap ? out_cap * 2 : 65536;
  while (new_cap < out_len + extra) new_cap *= 2;
  if (new_cap > MAX_OUTPUT_BYTES) new_cap = MAX_OUTPUT_BYTES;
  char *grown = (char *) realloc(out_buf, new_cap);
  if (grown == NULL) {
    out_overflow = 1;
    return -1;
  }
  out_buf = grown;
  out_cap = new_cap;
  return 0;
}

static void out_bytes(const char *data, size_t len) {
  if (out_reserve(len) != 0) return;
  memcpy(out_buf + out_len, data, len);
  out_len += len;
  if (out_len >= FLUSH_THRESHOLD) {
    flush_output();
  }
}

static void out_char(char c) {
  out_bytes(&c, 1);
}

static void out_str(const char *s) {
  out_bytes(s, strlen(s));
}

static void out_long(long long value) {
  char buffer[32];
  int len = snprintf(buffer, sizeof(buffer), "%lld", value);
  if (len > 0) out_bytes(buffer, (size_t) len);
}

static void out_reset(void) {
  out_len = 0;
  out_overflow = 0;
  sink_aborted = 0;
}

static void flush_output(void) {
  if (out_len == 0) return;
  jbyteArray chunk = (*sink_env)->NewByteArray(sink_env, (jsize) out_len);
  if (chunk == NULL) {
    (*sink_env)->ExceptionClear(sink_env);
    sink_aborted = 1;
    out_len = 0;
    return;
  }
  (*sink_env)->SetByteArrayRegion(sink_env, chunk, 0, (jsize) out_len,
                                  (const jbyte *) out_buf);
  (*sink_env)->CallVoidMethod(sink_env, sink_object, sink_on_data, chunk);
  (*sink_env)->DeleteLocalRef(sink_env, chunk);
  out_len = 0;
  if ((*sink_env)->ExceptionCheck(sink_env)) {
    (*sink_env)->ExceptionClear(sink_env);
    sink_aborted = 1;
  }
}

static void dump(char type) {
  out_char(type);
}

static void dump_file(struct Entity *entity) {
  out_char(entity->isdir ? 'D' : 'F');
  out_str(entity->name);
  out_char(sep);
  out_long(entity->sizeInBlocks);
  out_char(sep);
  out_long(entity->sizeInBytes);
  out_char(sep);
}

static const char *get_error(void) {
  switch (errno) {
    case EACCES:
      return " <No access>";
    case ENOENT:
    case ENOTDIR:
      return " <deleted>";
    default:
      return " <error>";
  }
}

static void dump_error(char type, const char *path,
                       long long sizeInBlocks, long long sizeInBytes) {
  const char *suffix = get_error();
  out_char(type);
  out_str(getName(path));
  out_str(suffix);
  out_char(sep);
  out_long(sizeInBlocks);
  out_char(sep);
  out_long(sizeInBytes);
  out_char(sep);
}

static struct Entity *make_entity_internal(const char *path, struct stat *stbuf) {
  struct Entity *e = (struct Entity *) malloc(sizeof(struct Entity));
  if (e == NULL) return NULL;
  e->name = strdup(getName(path));
  if (e->name == NULL) {
    free(e);
    return NULL;
  }
  e->sizeInBlocks = stbuf->st_blocks;
  e->sizeInBytes = stbuf->st_size;
  e->isdir = S_ISDIR(stbuf->st_mode);
  e->next = NULL;
  return e;
}

static size_t seen_slot(const ino_t *table, size_t cap, ino_t ino) {
  size_t i = (size_t) (((unsigned long long) ino * 0x9E3779B97F4A7C15ull) >> 32)
      & (cap - 1);
  while (table[i] != 0 && table[i] != ino) i = (i + 1) & (cap - 1);
  return i;
}

/* Remembers a directory. Returns 1 if it was visited before. */
static int seen_before(ino_t ino) {
  if (ino == 0) return 0;
  if (seen_count * 2 >= seen_cap) {
    size_t new_cap = seen_cap ? seen_cap * 2 : 4096;
    ino_t *grown = (ino_t *) calloc(new_cap, sizeof(ino_t));
    if (grown == NULL) return 0;
    for (size_t i = 0; i < seen_cap; i++) {
      if (seen_dirs[i] != 0) grown[seen_slot(grown, new_cap, seen_dirs[i])] = seen_dirs[i];
    }
    free(seen_dirs);
    seen_dirs = grown;
    seen_cap = new_cap;
  }
  size_t slot = seen_slot(seen_dirs, seen_cap, ino);
  if (seen_dirs[slot] == ino) return 1;
  seen_dirs[slot] = ino;
  seen_count++;
  return 0;
}

static void seen_reset(void) {
  free(seen_dirs);
  seen_dirs = NULL;
  seen_count = 0;
  seen_cap = 0;
}

static struct Entity *make_entity(const char *path) {
  struct stat stbuf;
  /* lstat(): symbolic links are reported as links and never followed, so a
     link does not "take" the space of its target. */
  if (lstat(path, &stbuf) < 0) return NULL;
  if (stbuf.st_dev != dev) return NULL;
  /* Directories cannot be hard linked, so meeting one twice means that it is
     bind mounted, e.g. /data/data and /data/user/0. Count it only once. */
  if (skip_bind_mounts && S_ISDIR(stbuf.st_mode) && seen_before(stbuf.st_ino)) {
    return NULL;
  }
  return make_entity_internal(path, &stbuf);
}

static char *makePath(const char *base, const char *name) {
  size_t baseLen = strlen(base);
  size_t nameLen = strlen(name);
  char *res = (char *) malloc(baseLen + nameLen + 2);
  if (res == NULL) return NULL;
  memcpy(res, base, baseLen);
  res[baseLen] = '/';
  memcpy(res + baseLen + 1, name, nameLen);
  res[baseLen + 1 + nameLen] = 0;
  return res;
}

void scan_dir(const char *path, struct Entity *dirEntity) {
  struct Entity *curr;
  struct Entity *prev;
  struct Entity *first = NULL;
  struct Entity **last = &first;

  DIR *dir = opendir(path);
  if (dir == NULL) {
    dump_error('D', path, dirEntity->sizeInBlocks, dirEntity->sizeInBytes);
    dump('Z');
    return;
  }
  dump_file(dirEntity);

  struct dirent *entity;
  while ((entity = readdir(dir)) != NULL) {
    if (entity->d_name[0] == 0 ||
        (entity->d_name[0] == '.' &&
         (entity->d_name[1] == 0 ||
          (entity->d_name[1] == '.' && entity->d_name[2] == 0)))) {
      continue;
    }
    char *entityPath = makePath(path, entity->d_name);
    if (entityPath == NULL) continue;
    struct Entity *e = make_entity(entityPath);
    free(entityPath);
    if (e == NULL) continue;
    if (!e->isdir) {
      dump_file(e);
      free((void *) e->name);
      free(e);
      continue;
    }
    *last = e;
    last = &(e->next);
  }
  *last = NULL;

  closedir(dir);

  curr = first;
  while (curr != NULL) {
    char *entityPath = makePath(path, curr->name);
    if (entityPath != NULL) {
      scan_dir(entityPath, curr);
      free(entityPath);
    }
    free((void *) curr->name);
    prev = curr;
    curr = curr->next;
    free(prev);
  }
  dump('Z');
}

static void scan_tree(const char *path) {
  struct stat stbuf;
  if (lstat(path, &stbuf) == -1) {
    dump_error('D', path, 1, 0);
    dump('Z');
    return;
  }
  dev = stbuf.st_dev;
  struct Entity *root = make_entity_internal(path, &stbuf);
  if (root == NULL) {
    dump_error('D', path, 1, 0);
    dump('Z');
    return;
  }
  scan_dir(path, root);
  free((void *) root->name);
  free(root);
}

/*
 * JNI entry point: walks the tree and streams the serialised records to
 * `sink.onData(byte[])`. The Java side consumes them incrementally, so the
 * progress dialog updates while the scan is running.
 *
 * `skip_binds` must only be set for real file systems: inode numbers of the FUSE
 * mounted shared storage are not guaranteed to be unique.
 *
 * Returns JNI_TRUE when the whole tree was delivered.
 */
JNIEXPORT jboolean JNICALL
Java_com_google_android_diskusage_datasource_fast_NativeScannerStream_scanNative(
    JNIEnv *env, jclass clazz, jstring jpath, jobject sink,
    jboolean skip_binds) {
  (void) clazz;
  const char *path = (*env)->GetStringUTFChars(env, jpath, NULL);
  if (path == NULL) return JNI_FALSE;

  jclass sink_class = (*env)->GetObjectClass(env, sink);
  if (sink_class == NULL) {
    (*env)->ReleaseStringUTFChars(env, jpath, path);
    return JNI_FALSE;
  }
  jmethodID on_data = (*env)->GetMethodID(env, sink_class, "onData", "([B)V");
  if (on_data == NULL) {
    (*env)->ExceptionClear(env);
    (*env)->ReleaseStringUTFChars(env, jpath, path);
    return JNI_FALSE;
  }

  pthread_mutex_lock(&out_lock);
  sink_env = env;
  sink_object = sink;
  sink_on_data = on_data;
  skip_bind_mounts = skip_binds == JNI_TRUE;
  out_reset();
  scan_tree(path);
  flush_output();
  seen_reset();
  jboolean complete = (!sink_aborted && !out_overflow) ? JNI_TRUE : JNI_FALSE;
  sink_env = NULL;
  sink_object = NULL;
  sink_on_data = NULL;
  free(out_buf);
  out_buf = NULL;
  out_cap = 0;
  out_len = 0;
  pthread_mutex_unlock(&out_lock);
  (*env)->ReleaseStringUTFChars(env, jpath, path);
  return complete;
}
