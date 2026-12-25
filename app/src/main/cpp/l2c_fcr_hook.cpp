/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

#include <android/log.h>
#include <cstring>
#include <string>
#include <vector>
#include <fcntl.h>
#include <unistd.h>
#include <sys/stat.h>
#include <elf.h>
#include <atomic>
#include <cinttypes>
#include <jni.h>

#include "l2c_fcr_hook.h"

extern "C" {
#include "xz.h"
}

#define LOG_TAG "LibrePodsHook"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static HookFunType hook_func = nullptr;

static uint8_t (*original_l2c_fcr_chk_chan_modes)(void *) = nullptr;

static tBTA_STATUS (*original_BTA_DmSetLocalDiRecord)(tSDP_DI_RECORD *, uint32_t *) = nullptr;

static std::atomic<bool> enableSdpHook(false);

uint8_t fake_l2c_fcr_chk_chan_modes(void *p_ccb) {
    LOGI("fake_l2c_fcr_chk_chan_modes called");
    uint8_t orig = 0;
    if (original_l2c_fcr_chk_chan_modes)
        orig = original_l2c_fcr_chk_chan_modes(p_ccb);

    LOGI("fake_l2c_fcr_chk_chan_modes: orig = %d, returning 1", orig);
    return 1;
}

tBTA_STATUS fake_BTA_DmSetLocalDiRecord(tSDP_DI_RECORD *p_device_info, uint32_t *p_handle) {
    const bool spoofVendor = enableSdpHook.load(std::memory_order_relaxed);
    LOGI("fake_BTA_DmSetLocalDiRecord called (spoof=%d)", spoofVendor ? 1 : 0);

    if (p_device_info && spoofVendor) {
        LOGI("fake_BTA_DmSetLocalDiRecord: modifying vendor to 0x004C, vendor_id_source to 0x0001");
        p_device_info->vendor = 0x004C;
        p_device_info->vendor_id_source = 0x0001;
    }

    tBTA_STATUS status = original_BTA_DmSetLocalDiRecord
            ? original_BTA_DmSetLocalDiRecord(p_device_info, p_handle)
            : BTA_FAILURE;
    LOGI("fake_BTA_DmSetLocalDiRecord: returning status %d", status);
    return status;
}

static bool decompressXZ(const uint8_t *input, size_t input_size, std::vector<uint8_t> &output) {
    if (!input || input_size == 0) {
        return false;
    }
    LOGI("decompressXZ called with input_size: %zu", input_size);

    xz_crc32_init();
#ifdef XZ_USE_CRC64
    xz_crc64_init();
#endif

    struct xz_dec *dec = xz_dec_init(XZ_DYNALLOC, 64U << 20);
    if (!dec) {
        LOGE("decompressXZ: xz_dec_init failed");
        return false;
    }
    LOGI("decompressXZ: xz_dec_init succeeded");

    struct xz_buf buf{};
    buf.in = input;
    buf.in_pos = 0;
    buf.in_size = input_size;

    constexpr size_t kMaxInitialAlloc = 64U << 20;
    size_t initial_size = input_size > (kMaxInitialAlloc / 4) ? kMaxInitialAlloc : input_size * 4;
    if (initial_size < 4096) initial_size = 4096;
    output.resize(initial_size);

    buf.out = output.data();
    buf.out_pos = 0;
    buf.out_size = output.size();

    LOGI("decompressXZ: entering decompression loop");
    while (true) {
        LOGI("decompressXZ: xz_dec_run iteration, buf.in_pos: %zu, buf.out_pos: %zu", buf.in_pos,
             buf.out_pos);
        enum xz_ret ret = xz_dec_run(dec, &buf);

        LOGI("decompressXZ: xz_dec_run returned %d", ret);

        if (ret == XZ_STREAM_END)
            break;

        if (ret != XZ_OK) {
            LOGE("decompressXZ: xz_dec_run error");
            xz_dec_end(dec);
            return false;
        }

        if (buf.out_pos == buf.out_size) {
            size_t old = output.size();
            LOGI("decompressXZ: resizing output to %zu", old * 2);
            output.resize(old * 2);
            buf.out = output.data();
            buf.out_size = output.size();
        }
    }

    output.resize(buf.out_pos);
    xz_dec_end(dec);
    LOGI("decompressXZ: decompression successful, output size: %zu", output.size());
    return true;
}

static bool getLibraryPath(const char *name, std::string &out) {
    LOGI("getLibraryPath called with name: %s", name);

    FILE *fp = fopen("/proc/self/maps", "r");
    if (!fp) {
        LOGE("getLibraryPath: fopen failed");
        return false;
    }

    char line[1024];

    LOGI("getLibraryPath: scanning /proc/self/maps");
    while (fgets(line, sizeof(line), fp)) {
        if (strstr(line, name)) {
            LOGI("getLibraryPath: found line containing %s", name);
            char *path = strchr(line, '/');
            if (path) {
                out = path;
                auto nl = out.find('\n');
                if (nl != std::string::npos) {
                    out.erase(nl);
                }
                LOGI("getLibraryPath: path found: %s", out.c_str());
                fclose(fp);
                return true;
            }
        }
    }

    fclose(fp);
    LOGI("getLibraryPath: failed to find path for %s", name);
    return false;
}

static uintptr_t getModuleBase(const char *name) {
    LOGI("getModuleBase called with name: %s", name);

    FILE *fp = fopen("/proc/self/maps", "r");
    if (!fp) {
        LOGE("getModuleBase: fopen failed");
        return 0;
    }

    char line[1024];
    uintptr_t base = 0;

    LOGI("getModuleBase: scanning /proc/self/maps");
    while (fgets(line, sizeof(line), fp)) {
        if (strstr(line, name)) {
            base = strtoull(line, nullptr, 16);
            LOGI("getModuleBase: found base at 0x%" PRIxPTR, base);
            break;
        }
    }

    fclose(fp);
    if (!base) {
        LOGI("getModuleBase: failed to find base for %s", name);
    }
    return base;
}

static bool isValidElf64(const std::vector<uint8_t> &elf) {
    if (elf.size() < sizeof(Elf64_Ehdr)) return false;
    auto *eh = reinterpret_cast<const Elf64_Ehdr *>(elf.data());
    if (memcmp(eh->e_ident, ELFMAG, SELFMAG) != 0) return false;
    if (eh->e_ident[EI_CLASS] != ELFCLASS64) return false;
    if (eh->e_shnum == 0 || eh->e_shstrndx >= eh->e_shnum) return false;
    size_t sh_table_size = static_cast<size_t>(eh->e_shnum) * sizeof(Elf64_Shdr);
    if (eh->e_shoff > elf.size() || sh_table_size > elf.size() - eh->e_shoff) return false;
    return true;
}

static uint64_t findSymbolInSections(const std::vector<uint8_t> &elf,
                                     const char *sym_sec_name,
                                     const char *str_sec_name,
                                     const char *symbol_substring) {
    if (!isValidElf64(elf)) return 0;

    auto *eh = reinterpret_cast<const Elf64_Ehdr *>(elf.data());
    auto *shdr = reinterpret_cast<const Elf64_Shdr *>(elf.data() + eh->e_shoff);
    const Elf64_Shdr &shstr_sec = shdr[eh->e_shstrndx];
    if (shstr_sec.sh_offset > elf.size() || shstr_sec.sh_size > elf.size() - shstr_sec.sh_offset) {
        return 0;
    }
    const char *shstr = reinterpret_cast<const char *>(elf.data() + shstr_sec.sh_offset);

    const Elf64_Shdr *symsec = nullptr;
    const Elf64_Shdr *strsec = nullptr;

    for (uint16_t i = 0; i < eh->e_shnum; ++i) {
        if (shdr[i].sh_name >= shstr_sec.sh_size) continue;
        const char *secname = shstr + shdr[i].sh_name;
        if (!strcmp(secname, sym_sec_name)) symsec = &shdr[i];
        if (!strcmp(secname, str_sec_name)) strsec = &shdr[i];
    }

    if (!symsec || !strsec) return 0;
    if (symsec->sh_offset > elf.size() || symsec->sh_size > elf.size() - symsec->sh_offset) return 0;
    if (strsec->sh_offset > elf.size() || strsec->sh_size > elf.size() - strsec->sh_offset) return 0;

    auto *symbols = reinterpret_cast<const Elf64_Sym *>(elf.data() + symsec->sh_offset);
    const char *strings = reinterpret_cast<const char *>(elf.data() + strsec->sh_offset);
    size_t count = symsec->sh_size / sizeof(Elf64_Sym);

    for (size_t i = 0; i < count; ++i) {
        if (symbols[i].st_name >= strsec->sh_size) continue;
        const char *name = strings + symbols[i].st_name;
        if (strstr(name, symbol_substring) && ELF64_ST_TYPE(symbols[i].st_info) == STT_FUNC) {
            LOGI("matched %s @ 0x%lx in %s", name,
                 (unsigned long) symbols[i].st_value, sym_sec_name);
            return symbols[i].st_value;
        }
    }
    return 0;
}

static uint64_t
findSymbolOffsetDynsym(const std::vector<uint8_t> &elf, const char *symbol_substring) {
    LOGI("findSymbolOffsetDynsym called with %s", symbol_substring);
    return findSymbolInSections(elf, ".dynsym", ".dynstr", symbol_substring);
}

static uint64_t findSymbolOffset(const std::vector<uint8_t> &elf, const char *symbol_substring) {
    LOGI("findSymbolOffset called with symbol_substring: %s", symbol_substring);
    return findSymbolInSections(elf, ".symtab", ".strtab", symbol_substring);
}

static bool hookLibrary(const char *libname) {
    LOGI("hookLibrary called with libname: %s", libname);

    if (!hook_func) {
        LOGE("hook_func not initialized");
        return false;
    }

    std::string path;
    if (!getLibraryPath(libname, path)) {
        LOGE("Failed to locate %s", libname);
        return false;
    }
    LOGI("hookLibrary: located path: %s", path.c_str());

    int fd = open(path.c_str(), O_RDONLY);
    if (fd < 0) {
        LOGE("hookLibrary: open failed");
        return false;
    }

    struct stat st{};
    if (fstat(fd, &st) != 0 || st.st_size < static_cast<off_t>(sizeof(Elf64_Ehdr))) {
        LOGE("hookLibrary: fstat failed or file too small");
        close(fd);
        return false;
    }
    LOGI("hookLibrary: opened file, size: %lld", (long long) st.st_size);

    std::vector<uint8_t> file(static_cast<size_t>(st.st_size));
    size_t totalRead = 0;
    while (totalRead < file.size()) {
        ssize_t n = read(fd, file.data() + totalRead, file.size() - totalRead);
        if (n <= 0) {
            if (n < 0 && errno == EINTR) continue;
            LOGE("hookLibrary: short read (%zu/%zu)", totalRead, file.size());
            close(fd);
            return false;
        }
        totalRead += static_cast<size_t>(n);
    }
    close(fd);

    if (!isValidElf64(file)) {
        LOGE("hookLibrary: invalid ELF64 image for %s", libname);
        return false;
    }

    auto *eh = reinterpret_cast<Elf64_Ehdr *>(file.data());
    auto *shdr = reinterpret_cast<Elf64_Shdr *>(file.data() + eh->e_shoff);
    const Elf64_Shdr &shstr_sec = shdr[eh->e_shstrndx];
    if (shstr_sec.sh_offset > file.size() || shstr_sec.sh_size > file.size() - shstr_sec.sh_offset) {
        LOGE("hookLibrary: invalid shstrtab bounds");
        return false;
    }
    const char *shstr = reinterpret_cast<const char *>(file.data() + shstr_sec.sh_offset);

    uint64_t chk_offset = 0;
    uint64_t sdp_offset = 0;

    for (uint16_t i = 0; i < eh->e_shnum; ++i) {
        if (shdr[i].sh_name >= shstr_sec.sh_size) continue;
        if (!strcmp(shstr + shdr[i].sh_name, ".gnu_debugdata")) {
            if (shdr[i].sh_offset > file.size() || shdr[i].sh_size > file.size() - shdr[i].sh_offset) {
                LOGE("hookLibrary: invalid .gnu_debugdata bounds");
                break;
            }
            LOGI("hookLibrary: found .gnu_debugdata section");

            std::vector<uint8_t> compressed(file.begin() + shdr[i].sh_offset,
                                            file.begin() + shdr[i].sh_offset + shdr[i].sh_size);

            std::vector<uint8_t> decompressed;

            if (decompressXZ(compressed.data(), compressed.size(), decompressed)) {

                chk_offset = findSymbolOffset(decompressed, "l2c_fcr_chk_chan_modes");

                sdp_offset = findSymbolOffset(decompressed, "BTA_DmSetLocalDiRecord");
            } else {
                LOGE("debugdata decompress failed");
            }

            break;
        }
    }

    if (!chk_offset) {
        LOGI("fallback dynsym chk");
        chk_offset = findSymbolOffsetDynsym(file, "l2c_fcr_chk_chan_modes");
    }

    if (!sdp_offset) {
        LOGI("fallback dynsym sdp");
        sdp_offset = findSymbolOffsetDynsym(file, "BTA_DmSetLocalDiRecord");
    }

    uintptr_t base = getModuleBase(libname);
    if (!base) {
        LOGE("hookLibrary: getModuleBase failed");
        return false;
    }

    if (chk_offset) {
        void *target = reinterpret_cast<void *>(base + chk_offset);
        hook_func(target, (void *) fake_l2c_fcr_chk_chan_modes,
                  (void **) &original_l2c_fcr_chk_chan_modes);
        LOGI("hooked chk");
    }

    if (sdp_offset) {
        void *target = reinterpret_cast<void *>(base + sdp_offset);
        hook_func(target, (void *) fake_BTA_DmSetLocalDiRecord,
                  (void **) &original_BTA_DmSetLocalDiRecord);
        LOGI("hooked sdp");
    }

    return chk_offset || sdp_offset;
}

static void on_library_loaded(const char *name, void *) {
    if (!name) return;
    LOGI("on_library_loaded called with name: %s", name);

    if (strstr(name, "libbluetooth_jni.so")) {
        LOGI("Bluetooth JNI loaded");
        hookLibrary("libbluetooth_jni.so");
    }

    if (strstr(name, "libbluetooth_qti.so")) {
        LOGI("Bluetooth QTI loaded");
        hookLibrary("libbluetooth_qti.so");
    }
}

extern "C" [[gnu::visibility("default")]]
[[gnu::used]]
NativeOnModuleLoaded native_init(const NativeAPIEntries *entries) {
    LOGI("native_init called with entries: %p", entries);
    hook_func = (HookFunType) entries->hook_func;
    LOGI("LibrePodsNativeHook initialized, sdp hook enabled: %d",
         enableSdpHook.load(std::memory_order_relaxed));
    return on_library_loaded;
}

extern "C" JNIEXPORT void JNICALL
Java_com_podspaw_protocol_NativeBridge_setSdpHook(JNIEnv *, jobject thiz,
                                                            jboolean enable) {
    LOGI("setSdpHook called with enable: %d", enable);
    enableSdpHook.store(enable, std::memory_order_relaxed);

    LOGI("sdp hook enabled: %d", enable);
}
