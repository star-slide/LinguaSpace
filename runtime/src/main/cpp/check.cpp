#include <jni.h>
#include <elf.h>
#include <fcntl.h>
#include <unistd.h>
#include <cstring>

static bool compatible(int fd) {
    Elf64_Ehdr header{};
    if (pread(fd, &header, sizeof(header), 0) != sizeof(header) ||
        memcmp(header.e_ident, ELFMAG, SELFMAG) ||
        header.e_ident[EI_CLASS] != ELFCLASS64 ||
        header.e_ident[EI_DATA] != ELFDATA2LSB ||
        header.e_machine != EM_AARCH64 || header.e_type != ET_DYN ||
        header.e_phentsize != sizeof(Elf64_Phdr) || header.e_phnum > 1024 ||
        header.e_phoff > INT64_MAX - 1024 * sizeof(Elf64_Phdr)) return false;
    const auto page = static_cast<Elf64_Xword>(sysconf(_SC_PAGESIZE));
    bool loadable = false;
    for (unsigned i = 0; i < header.e_phnum; ++i) {
        Elf64_Phdr segment{};
        if (pread(fd, &segment, sizeof(segment), header.e_phoff + i * sizeof(segment))
            != sizeof(segment)) return false;
        if (segment.p_type != PT_LOAD) continue;
        if (segment.p_align < page || segment.p_vaddr % page != segment.p_offset % page)
            return false;
        loadable = true;
    }
    return loadable;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_coke_nestspace_container_loader_NativeLibs_compatible(
    JNIEnv* env, jobject, jstring path) {
    const char* file = env->GetStringUTFChars(path, nullptr);
    if (!file) return JNI_FALSE;
    int fd = open(file, O_RDONLY | O_CLOEXEC | O_NOFOLLOW);
    env->ReleaseStringUTFChars(path, file);
    if (fd < 0) return JNI_FALSE;
    bool ok = compatible(fd);
    close(fd);
    return ok;
}
