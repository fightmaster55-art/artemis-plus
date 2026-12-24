//go:build android

// Command lib is the JNI side of the engine, built as libtailnet.so (see ../build.sh).
// Java counterpart: de.max.sessiondeck.tailnet.TailnetNative.
package main

/*
#cgo LDFLAGS: -llog
#include <stdlib.h>
#include <string.h>
#include <jni.h>
#include <android/log.h>

static char *copyString(JNIEnv *env, jstring s) {
	if (s == NULL) return NULL;
	const char *c = (*env)->GetStringUTFChars(env, s, NULL);
	if (c == NULL) return NULL;
	char *r = strdup(c);
	(*env)->ReleaseStringUTFChars(env, s, c);
	return r;
}
static jbyteArray newBytes(JNIEnv *env, const void *p, int n) {
	jbyteArray a = (*env)->NewByteArray(env, n);
	if (a != NULL && n > 0) (*env)->SetByteArrayRegion(env, a, 0, n, p);
	return a;
}
static void logLine(const char *s) { __android_log_write(ANDROID_LOG_INFO, "Tailnet", s); }
*/
import "C"

import (
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
	"unsafe"

	"artemisplus/tailnet/engine"
)

var node engine.Engine

func main() {}

func str(env *C.JNIEnv, s C.jstring) string {
	c := C.copyString(env, s)
	if c == nil {
		return ""
	}
	defer C.free(unsafe.Pointer(c))
	return C.GoString(c)
}

// Results go back as UTF-8 bytes: JNI strings use a different encoding for emoji in names.
func bytes(env *C.JNIEnv, b []byte) C.jbyteArray {
	if len(b) == 0 {
		return C.newBytes(env, nil, 0)
	}
	return C.newBytes(env, unsafe.Pointer(&b[0]), C.int(len(b)))
}

// result is {"value": ...} or {"error": ...}.
func result(env *C.JNIEnv, value string, err error) C.jbyteArray {
	r := map[string]string{"value": value}
	if err != nil {
		r = map[string]string{"error": err.Error()}
	}
	b, _ := json.Marshal(r)
	return bytes(env, b)
}

func logf(format string, a ...any) {
	c := C.CString(fmt.Sprintf(format, a...))
	defer C.free(unsafe.Pointer(c))
	C.logLine(c)
}

//export Java_de_max_sessiondeck_tailnet_TailnetNative_start
func Java_de_max_sessiondeck_tailnet_TailnetNative_start(env *C.JNIEnv, _ C.jclass, dir, hostname C.jstring) C.jbyteArray {
	d := str(env, dir)
	// Android sets neither, and Go would fall back to directories the app cannot write to.
	os.Setenv("HOME", d)
	os.Setenv("TMPDIR", filepath.Join(d, "tmp"))
	os.MkdirAll(filepath.Join(d, "tmp"), 0o700)
	return result(env, "", node.Start(engine.Config{Dir: d, Hostname: str(env, hostname), Logf: logf}))
}

//export Java_de_max_sessiondeck_tailnet_TailnetNative_stop
func Java_de_max_sessiondeck_tailnet_TailnetNative_stop(env *C.JNIEnv, _ C.jclass) { node.Stop() }

//export Java_de_max_sessiondeck_tailnet_TailnetNative_logout
func Java_de_max_sessiondeck_tailnet_TailnetNative_logout(env *C.JNIEnv, _ C.jclass) C.jbyteArray {
	return result(env, "", node.Logout())
}

//export Java_de_max_sessiondeck_tailnet_TailnetNative_status
func Java_de_max_sessiondeck_tailnet_TailnetNative_status(env *C.JNIEnv, _ C.jclass) C.jbyteArray {
	b, _ := json.Marshal(node.Status())
	return bytes(env, b)
}

//export Java_de_max_sessiondeck_tailnet_TailnetNative_route
func Java_de_max_sessiondeck_tailnet_TailnetNative_route(env *C.JNIEnv, _ C.jclass, host C.jstring, httpPort C.jint) C.jbyteArray {
	lo, err := node.Route(str(env, host), int(httpPort))
	return result(env, lo, err)
}

//export Java_de_max_sessiondeck_tailnet_TailnetNative_setNetwork
func Java_de_max_sessiondeck_tailnet_TailnetNative_setNetwork(env *C.JNIEnv, _ C.jclass, state C.jstring) {
	if err := node.SetNetwork(str(env, state)); err != nil {
		logf("network state: %v", err)
	}
}
