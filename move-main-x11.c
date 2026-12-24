#include <stdio.h>
#include <stdlib.h>
#include <X11/Xlib.h>
#include <X11/extensions/Xrandr.h>

int main(int argc, char **argv) {
    if (argc != 2) return 2;
    Display *display = XOpenDisplay(NULL);
    if (!display) return 1;
    Window root = DefaultRootWindow(display);
    XRRScreenResources *resources = XRRGetScreenResourcesCurrent(display, root);
    RROutput primary = XRRGetOutputPrimary(display, root);
    XRROutputInfo *output = resources && primary ?
        XRRGetOutputInfo(display, resources, primary) : NULL;
    XRRCrtcInfo *crtc = output && output->crtc ?
        XRRGetCrtcInfo(display, resources, output->crtc) : NULL;
    int result = 1;
    if (crtc) {
        Status status = XRRSetCrtcConfig(display, resources, output->crtc,
            CurrentTime, atoi(argv[1]), crtc->y, crtc->mode, crtc->rotation,
            crtc->outputs, crtc->noutput);
        result = status != Success;
        XRRFreeCrtcInfo(crtc);
    }
    if (output) XRRFreeOutputInfo(output);
    if (resources) XRRFreeScreenResources(resources);
    XCloseDisplay(display);
    return result;
}
