#ifndef DXC_WIN32_ADAPTER_H
#define DXC_WIN32_ADAPTER_H

/*
 * Which Direct3D 12 adapter the window draws with, chosen without being asked: a hardware
 * adapter (from DXGI's enumeration) where one makes a device, WARP
 * (IDXGIFactory4::EnumWarpAdapter) otherwise, as on a virtual machine or a CI runner with no GPU.
 * Standard practice; no environment variable decides it. Not hardware: an adapter flagged
 * DXGI_ADAPTER_FLAG_SOFTWARE, and the Microsoft Basic Render Driver (vendor 0x1414, device
 * 0x8C), the software rasteriser Windows lists where no GPU driver is loaded. The GitHub
 * Windows runners list it without the software flag, and the window took it as hardware (run
 * 48233676984, both runners: "adapter: hardware Microsoft Basic Render Driver").
 */
enum { DXC_ADAPTER_HARDWARE, DXC_ADAPTER_WARP };

/** DXGI_ADAPTER_FLAG_SOFTWARE, without DXGI's header. */
#define DXC_ADAPTER_FLAG_SOFTWARE 2u

/** Whether an adapter DXGI lists (its Flags, VendorId and DeviceId) is a hardware one. */
static int dxc_adapter_is_hardware(unsigned flags, unsigned vendor, unsigned device) {
    if (flags & DXC_ADAPTER_FLAG_SOFTWARE) return 0;
    // The Microsoft Basic Render Driver.
    if (vendor == 0x1414 && device == 0x8C) return 0;
    return 1;
}

/** The choice, given how many hardware adapters made a device (0 or more). */
static int dxc_adapter_choice(int hardware_devices) {
    return hardware_devices > 0 ? DXC_ADAPTER_HARDWARE : DXC_ADAPTER_WARP;
}

/** Why, for the log line. */
static const char *dxc_adapter_choice_reason(int hardware_devices) {
    return hardware_devices > 0 ? "a hardware adapter made a device" : "no hardware adapter";
}

#endif
