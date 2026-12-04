#ifndef DXC_WIN32_ADAPTER_H
#define DXC_WIN32_ADAPTER_H

/*
 * Which Direct3D 12 adapter the window draws with, chosen without being asked: a hardware
 * adapter (from DXGI's enumeration, DXGI_ADAPTER_FLAG_SOFTWARE skipped) where one makes a
 * device, WARP (IDXGIFactory4::EnumWarpAdapter) otherwise, as on a virtual machine or a CI
 * runner with no GPU. Standard practice; no environment variable decides it.
 */
enum { DXC_ADAPTER_HARDWARE, DXC_ADAPTER_WARP };

/** The choice, given how many hardware adapters made a device (0 or more). */
static int dxc_adapter_choice(int hardware_devices) {
    return hardware_devices > 0 ? DXC_ADAPTER_HARDWARE : DXC_ADAPTER_WARP;
}

/** Why, for the log line. */
static const char *dxc_adapter_choice_reason(int hardware_devices) {
    return hardware_devices > 0 ? "a hardware adapter made a device" : "no hardware adapter";
}

#endif
