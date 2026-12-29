#include <EGL/egl.h>
#include <GLES3/gl3.h>
#include <jni.h>
#include <stdio.h>

#if defined(__aarch64__)
#define ABI "arm64-v8a"
#elif defined(__x86_64__)
#define ABI "x86_64"
#else
#error Unsupported platform
#endif

JNIEXPORT jstring JNICALL
Java_org_modavd_lab_hardware_Probe_measure(JNIEnv *env, jclass clazz) {
    (void)clazz;
    EGLDisplay d = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    EGLConfig config;
    EGLint count;
    const EGLint attr[] = { EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE,
                            EGL_OPENGL_ES3_BIT, EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8,
                            EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8, EGL_NONE };
    const EGLint pbuf[] = {EGL_WIDTH, 4, EGL_HEIGHT, 4, EGL_NONE};
    const EGLint props[] = {EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE};
    if (!eglInitialize(d, NULL, NULL) ||
        !eglChooseConfig(d, attr, &config, 1, &count) || count != 1) return NULL;
    EGLSurface surface = eglCreatePbufferSurface(d, config, pbuf);
    EGLContext ctx = eglCreateContext(d, config, EGL_NO_CONTEXT, props);
    if (surface == EGL_NO_SURFACE || ctx == EGL_NO_CONTEXT ||
        !eglMakeCurrent(d, surface, surface, ctx)) return NULL;
    GLubyte p[4] = {0};
    glClearColor(1, 0, 1, 1);
    glClear(GL_COLOR_BUFFER_BIT);
    glReadPixels(1, 1, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, p);
    if (glGetError() != GL_NO_ERROR) return NULL;
    char s[2048];
    snprintf(s, sizeof s, ABI "\n%s\n%s\n%s\n%02x%02x%02x%02x",
             glGetString(GL_VENDOR), glGetString(GL_RENDERER), glGetString(GL_VERSION),
             p[0], p[1], p[2], p[3]);
    eglMakeCurrent(d, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    eglDestroyContext(d, ctx);
    eglDestroySurface(d, surface);
    eglTerminate(d);
    return (*env)->NewStringUTF(env, s);
}
