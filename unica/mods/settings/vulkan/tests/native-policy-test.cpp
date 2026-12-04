/* SPDX-License-Identifier: GPL-3.0-or-later */
#include <jni.h>
#include <link.h>
#include <stdint.h>
#include <string.h>
#include <vector>
#include <cassert>
#include <cstdio>

static dl_phdr_info image;
static int fake_iterate(int (*callback)(dl_phdr_info*, size_t, void*), void* opaque) {
    return callback(&image, sizeof(image), opaque);
}
// Test the ARM64 layout validation against a synthetic mapped image on the host.
#define __aarch64__ 1
#define dl_iterate_phdr fake_iterate
#include "../native/policy.cpp"
#undef dl_iterate_phdr

int main() {
    std::vector<unsigned char> bytes(kCache + 4096);
    ElfW(Phdr) phdr[2] = {};
    phdr[0].p_type = PT_LOAD;
    phdr[0].p_flags = PF_R | PF_W | PF_X;
    phdr[0].p_memsz = bytes.size();
    phdr[1].p_type = PT_NOTE;
    phdr[1].p_vaddr = 4096;
    phdr[1].p_memsz = sizeof(ElfW(Nhdr)) + 4 + sizeof(kBuildId);
    image.dlpi_name = "/system/lib64/libhwui.so";
    image.dlpi_addr = reinterpret_cast<uintptr_t>(bytes.data());
    image.dlpi_phdr = phdr;
    image.dlpi_phnum = 2;
    ElfW(Nhdr) note = {4, sizeof(kBuildId), NT_GNU_BUILD_ID};
    memcpy(bytes.data()+4096,&note,sizeof(note));
    memcpy(bytes.data()+4096+sizeof(note),"GNU\0",4);
    memcpy(bytes.data()+4096+sizeof(note)+4,kBuildId,sizeof(kBuildId));
    memcpy(bytes.data()+kCode,kCodeBytes,sizeof(kCodeBytes));
    auto* value = reinterpret_cast<uint32_t*>(bytes.data()+kCache);
    *value = 0x80;
    assert(Java_io_mesalabs_unica_vulkan_NativeVulkan_nSupported(nullptr,nullptr));
    assert(Java_io_mesalabs_unica_vulkan_NativeVulkan_nForceOpenGl(nullptr,nullptr)==0 && *value==0);
    assert(Java_io_mesalabs_unica_vulkan_NativeVulkan_nForceOpenGl(nullptr,nullptr)==0 && *value==0);
    *value = 1;
    assert(Java_io_mesalabs_unica_vulkan_NativeVulkan_nForceOpenGl(nullptr,nullptr)==1 && *value==1);
    *value = 0x80;
    bytes[kCode] ^= 1;
    assert(Java_io_mesalabs_unica_vulkan_NativeVulkan_nForceOpenGl(nullptr,nullptr)==-1 && *value==0x80);
    bytes[kCode] ^= 1;
    bytes[4096+sizeof(note)+4] ^= 1;
    assert(!Java_io_mesalabs_unica_vulkan_NativeVulkan_nSupported(nullptr,nullptr));
    bytes[4096+sizeof(note)+4] ^= 1;
    phdr[0].p_flags = PF_R | PF_X;
    assert(Java_io_mesalabs_unica_vulkan_NativeVulkan_nForceOpenGl(nullptr,nullptr)==-1 && *value==0x80);
    phdr[0].p_flags = PF_R | PF_W | PF_X;
    phdr[1].p_memsz = 4;
    assert(!Java_io_mesalabs_unica_vulkan_NativeVulkan_nSupported(nullptr,nullptr));
    puts("Native Vulkan: guarded layout, initial GL selection, no initialized-context mutation, unknown build/code and mapping rejection passed");
}
