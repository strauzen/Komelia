// Preloaded into Komelia by komelia.sh so skiko can draw on the GPU under XWayland.
//
// Skiko 0.150.1's LinuxOpenGLSwingRedrawer takes the first config glXChooseFBConfig returns and
// asks glXGetVisualFromFBConfig for its visual. XWayland lists pbuffer-only configs first, which
// have none, so skiko gives up and draws on the CPU. This moves the configs that do have a visual
// to the front, keeping their order; every config still matches what the caller asked for.
//
// Build: gcc -shared -fPIC -O2 -o libkomelia-glxfix.so glxfix.c -ldl -lGL
#define _GNU_SOURCE
#include <GL/glx.h>
#include <X11/Xutil.h>
#include <dlfcn.h>
#include <stdlib.h>
#include <string.h>

// Only Komelia itself needs this: keep it out of the browsers and helpers the app starts.
__attribute__((constructor)) static void forget_preload(void) { unsetenv("LD_PRELOAD"); }

GLXFBConfig *glXChooseFBConfig(Display *dpy, int screen, const int *attribs, int *count) {
    static GLXFBConfig *(*real)(Display *, int, const int *, int *);
    if (!real) real = (GLXFBConfig * (*)(Display *, int, const int *, int *)) dlsym(RTLD_NEXT, "glXChooseFBConfig");
    if (!real) return NULL;
    GLXFBConfig *configs = real(dpy, screen, attribs, count);
    if (!configs || !count || *count < 2) return configs;

    int n = *count, front = 0;
    GLXFBConfig *rest = malloc(sizeof(GLXFBConfig) * n);
    if (!rest) return configs;
    int back = 0;
    for (int i = 0; i < n; i++) {
        XVisualInfo *vi = glXGetVisualFromFBConfig(dpy, configs[i]);
        if (vi) {
            XFree(vi);
            configs[front++] = configs[i];
        } else {
            rest[back++] = configs[i];
        }
    }
    memcpy(configs + front, rest, sizeof(GLXFBConfig) * back);
    free(rest);
    return configs;
}
