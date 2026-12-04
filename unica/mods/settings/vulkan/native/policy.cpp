/* Copyright (c) 2026 Rezoss
 * SPDX-License-Identifier: GPL-3.0-or-later */
#include <jni.h>
#include <link.h>
#include <elf.h>
#include <string.h>
#include <stdint.h>
#include "layouts.h"

namespace {
struct Image { uint32_t* cache = nullptr; };
bool contains(const dl_phdr_info* info, uintptr_t offset, size_t size, unsigned flags) {
    for (size_t i = 0; i < info->dlpi_phnum; ++i) {
        const auto& p = info->dlpi_phdr[i];
        if (p.p_type == PT_LOAD && (p.p_flags & flags) == flags && offset >= p.p_vaddr
                && size <= p.p_memsz && offset - p.p_vaddr <= p.p_memsz - size) return true;
    }
    return false;
}
int inspect(dl_phdr_info* info, size_t, void* opaque) {
    const char* path = info->dlpi_name;
    if (!path) return 0;
    const char* leaf = strrchr(path, '/');
    if (!leaf || strcmp(leaf + 1, "libhwui.so") != 0) return 0;
    if (!contains(info, kCode, sizeof(kCodeBytes), PF_R | PF_X)
            || !contains(info, kCache, sizeof(uint32_t), PF_R | PF_W) || kCache % alignof(uint32_t)) return 1;
    bool matched = false;
    for (size_t i = 0; i < info->dlpi_phnum; ++i) {
        const auto& p = info->dlpi_phdr[i];
        if (p.p_type != PT_NOTE || !contains(info, p.p_vaddr, p.p_memsz, PF_R)) continue;
        const auto* cursor = reinterpret_cast<const unsigned char*>(info->dlpi_addr + p.p_vaddr);
        size_t remain = p.p_memsz;
        while (remain >= sizeof(ElfW(Nhdr))) {
            ElfW(Nhdr) note;
            memcpy(&note, cursor, sizeof(note));
            size_t names = (size_t(note.n_namesz) + 3) & ~size_t(3);
            size_t desc = (size_t(note.n_descsz) + 3) & ~size_t(3);
            if (names < note.n_namesz || desc < note.n_descsz || names > remain - sizeof(note)
                    || desc > remain - sizeof(note) - names) break;
            const auto* name = cursor + sizeof(note);
            const auto* value = name + names;
            if (note.n_type == NT_GNU_BUILD_ID && note.n_namesz == 4 && memcmp(name,"GNU\0",4) == 0
                    && note.n_descsz == sizeof(kBuildId) && memcmp(value,kBuildId,sizeof(kBuildId)) == 0) matched = true;
            size_t used = sizeof(note) + names + desc;
            cursor += used; remain -= used;
        }
    }
    if (!matched || memcmp(reinterpret_cast<const void*>(info->dlpi_addr + kCode), kCodeBytes, sizeof(kCodeBytes)) != 0) return 1;
    static_cast<Image*>(opaque)->cache = reinterpret_cast<uint32_t*>(info->dlpi_addr + kCache);
    return 1;
}
uint32_t* cache() { Image image; dl_iterate_phdr(inspect, &image); return image.cache; }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_io_mesalabs_unica_vulkan_NativeVulkan_nSupported(JNIEnv*, jclass) {
    return cache() ? JNI_TRUE : JNI_FALSE;
}
extern "C" JNIEXPORT jint JNICALL
Java_io_mesalabs_unica_vulkan_NativeVulkan_nForceOpenGl(JNIEnv*, jclass) {
    uint32_t* field = cache();
    if (!field) return -1;
    uint32_t before = 0x80; // Properties::RenderPipelineType::NotInitialized
    if (__atomic_compare_exchange_n(field, &before, 0, false, __ATOMIC_ACQ_REL, __ATOMIC_ACQUIRE)) return 0;
    // Never switch an initialized Vulkan context in place. The UI restarts apps.
    return before == 0 ? 0 : 1;
}
