// Guest-local Unity UI adapter. Only IL2CPP's exported embedding API is used.
// No code edits, binary offsets, or persistent pointers to managed objects.
#include <jni.h>
#include <dlfcn.h>
#include <algorithm>
#include <array>
#include <cstdint>
#include <cstring>
#include <unistd.h>

namespace {
using Ref = void*;
struct Api {
    Ref (*domain_get)();
    Ref* (*domain_get_assemblies)(Ref, size_t*);
    Ref (*assembly_get_image)(Ref);
    const char* (*image_get_name)(Ref);
    Ref (*class_from_name)(Ref, const char*, const char*);
    Ref (*class_get_type)(Ref);
    Ref (*type_get_object)(Ref);
    Ref (*class_get_method_from_name)(Ref, const char*, int);
    Ref (*class_get_methods)(Ref, void**);
    const char* (*method_get_name)(Ref);
    uint32_t (*method_get_param_count)(Ref);
    Ref (*method_get_param)(Ref, uint32_t);
    char* (*type_get_name)(Ref);
    void (*free)(void*);
    Ref (*runtime_invoke)(Ref, Ref, void**, Ref*);
    Ref (*object_get_class)(Ref);
    Ref (*object_unbox)(Ref);
    Ref (*thread_current)();
    uint32_t (*array_length)(Ref);
    int32_t (*string_length)(Ref);
    const jchar* (*string_chars)(Ref);
    Ref (*string_new_utf16)(const jchar*, int32_t);

    bool resolve(void* handle) {
#define API(name) name = reinterpret_cast<decltype(name)>(dlsym(handle, "il2cpp_" #name)); if (!name) return false
        API(domain_get); API(domain_get_assemblies); API(assembly_get_image);
        API(image_get_name); API(class_from_name); API(class_get_type); API(type_get_object);
        API(class_get_method_from_name); API(class_get_methods); API(method_get_name);
        API(method_get_param_count); API(method_get_param); API(type_get_name); API(free);
        API(runtime_invoke); API(object_get_class); API(object_unbox); API(thread_current);
        API(array_length); API(string_length); API(string_chars); API(string_new_utf16);
#undef API
        return true;
    }

    Ref type(const char* module, const char* ns, const char* name) const {
        size_t count = 0;
        auto all = domain_get_assemblies(domain_get(), &count);
        for (size_t i = 0; all && i < count; ++i) {
            auto image = assembly_get_image(all[i]);
            const auto file = image ? image_get_name(image) : nullptr;
            if (file && std::strcmp(file, module) == 0) return class_from_name(image, ns, name);
        }
        return nullptr;
    }

    // Reject same-arity generic or array overloads, e.g. Array.GetValue(int[]).
    Ref overload(Ref klass, const char* name, const char* arg, uint32_t argc = 1) const {
        if (!klass) return nullptr;
        void* cursor = nullptr;
        while (auto method = class_get_methods(klass, &cursor)) {
            if (std::strcmp(method_get_name(method), name) || method_get_param_count(method) != argc)
                continue;
            auto actual = type_get_name(method_get_param(method, 0));
            bool match = actual && !std::strcmp(actual, arg);
            if (actual) free(actual);
            if (match && argc >= 2) {
                auto flag = type_get_name(method_get_param(method, 1));
                match = flag && !std::strcmp(flag, "System.Boolean");
                if (flag) free(flag);
            }
            if (match && argc == 3) {
                auto flag = type_get_name(method_get_param(method, 2));
                match = flag && !std::strcmp(flag, "System.Boolean");
                if (flag) free(flag);
            }
            if (match) return method;
        }
        return nullptr;
    }

    Ref invoke(Ref method, Ref target = nullptr, void** args = nullptr) const {
        if (!method) return nullptr;
        Ref exception = nullptr;
        auto result = runtime_invoke(method, target, args, &exception);
        return exception ? nullptr : result;
    }
};

#include "tmp_fonts.h"

struct Unity : TmpFonts {
    Ref find{}, element{}, identifier{}, active{};
    std::array<Ref, 3> labels{};
    std::array<Ref, 2> fields{};
    int fontError = 0;
    bool initialized = false;
    void* library = nullptr;
    int prepare(const char* path) {
        if (initialized) return thread_current() ? 0 : -3;
        if (!library) {
            library = dlopen(path, RTLD_NOW | RTLD_NOLOAD);
            if (!library) library = dlopen("libil2cpp.so", RTLD_NOW | RTLD_NOLOAD);
        }
        if (!library) return -1;
        if (!resolve(library)) return -2;
        if (!domain_get() || !thread_current()) return -3;
        auto object = type("UnityEngine.CoreModule.dll", "UnityEngine", "Object");
        auto behaviour = type("UnityEngine.CoreModule.dll", "UnityEngine", "Behaviour");
        if (!object || !behaviour) return -4;
        find = overload(object, "FindObjectsOfType", "System.Type");
        if (!find) find = overload(object, "FindObjectsOfType", "System.Type", 2);
        if (!find) return -5;
        element = overload(type("mscorlib.dll", "System", "Array"), "GetValue", "System.Int32");
        if (!element) return -6;
        identifier = class_get_method_from_name(object, "GetInstanceID", 0);
        active = class_get_method_from_name(behaviour, "get_isActiveAndEnabled", 0);
        if (!identifier || !active) return -7;
        labels = {type("UnityEngine.UI.dll", "UnityEngine.UI", "Text"),
                  type("Unity.TextMeshPro.dll", "TMPro", "TMP_Text"),
                  type("UnityEngine.TextRenderingModule.dll", "UnityEngine", "TextMesh")};
        fields = {type("UnityEngine.UI.dll", "UnityEngine.UI", "InputField"),
                  type("Unity.TextMeshPro.dll", "TMPro", "TMP_InputField")};
        if (!labels[0] && !labels[1] && !labels[2]) return -8;
        initialized = true;
        return 0;
    }

    Ref list(Ref klass) const {
        bool inactive = false;
        void* args[] = {type_get_object(class_get_type(klass)), &inactive};
        return args[0] ? invoke(find, nullptr, args) : nullptr;
    }

    int apply(JNIEnv* env, jobject frame, jmethodID visit, jmethodID committed, jmethodID glyphs) {
        for (auto klass : fields) {
            if (!klass) continue;
            auto inputs = list(klass);
            if (!inputs) return -9;
            if (array_length(inputs)) return -10;
        }
        int seen = 0;
        for (int kind = 0; kind < 3; ++kind) {
            if (!labels[kind]) continue;
            auto objects = list(labels[kind]);
            if (!objects) return -9;
            auto count = std::min<uint32_t>(array_length(objects), 128);
            for (uint32_t i = 0; i < count; ++i) {
                void* index[] = {&i};
                auto label = invoke(element, objects, index);
                if (!label) continue;
                if (kind != 2) {
                    auto enabled = invoke(active, label);
                    if (!enabled || !*static_cast<bool*>(object_unbox(enabled))) continue;
                }
                auto id = invoke(identifier, label);
                if (!id) continue;
                const auto key = *static_cast<int32_t*>(object_unbox(id));
                auto cls = object_get_class(label);
                auto getter = class_get_method_from_name(cls, "get_text", 0);
                auto setter = class_get_method_from_name(cls, "set_text", 1);
                if (!getter || !setter) continue;
                auto text = invoke(getter, label);
                if (!text) continue;
                const int size = string_length(text);
                if (size < 1 || size > 1024) continue;
                ++seen;
                auto current = env->NewString(string_chars(text), size);
                if (!current) return -11;
                auto replacement = static_cast<jstring>(env->CallObjectMethod(frame, visit, key, kind, current));
                env->DeleteLocalRef(current);
                if (env->ExceptionCheck()) return -11;
                if (!replacement) {
                    if (kind == 1 && !fontError && seen <= 24) {
                        // Pre-translated scripts already provide Chinese before set_text.
                        // Probe newly observed text components, including a common simplified glyph.
                        static std::array<int32_t, 128> prepared{};
                        static size_t head = 0;
                        if (std::find(prepared.begin(), prepared.end(), key) == prepared.end()) {
                            prepared[head++ % prepared.size()] = key;
                            const jchar sample[] = {0x8bd1, 0x7b80};
                            auto probe = string_new_utf16(sample, 2);
                            if (probe) {
                                int status = ensureGlyphs(library, label, probe);
                                if (status < 0) fontError = status;
                                env->CallVoidMethod(frame, glyphs, status);
                                if (env->ExceptionCheck()) return -11;
                            }
                        }
                    }
                    continue;
                }
                auto len = env->GetStringLength(replacement);
                const auto* chars = env->GetStringChars(replacement, nullptr);
                if (!chars) return -11;
                auto translated = string_new_utf16(chars, len);
                env->ReleaseStringChars(replacement, chars);
                env->DeleteLocalRef(replacement);
                if (!translated) continue;
                if (kind == 1) {
                    const auto status = fontError ? fontError : ensureGlyphs(library, label, translated);
                    if (status < 0) fontError = status;
                    env->CallVoidMethod(frame, glyphs, status);
                    if (env->ExceptionCheck()) return -11;
                }
                Ref error = nullptr;
                void* args[] = {translated};
                runtime_invoke(setter, label, args, &error);
                auto after = error ? nullptr : invoke(getter, label);
                if (after && string_length(after) == len &&
                    !std::memcmp(string_chars(after), string_chars(translated), sizeof(jchar) * len)) {
                    env->CallVoidMethod(frame, committed, key);
                    if (env->ExceptionCheck()) return -11;
                }
            }
        }
        return seen;
    }
};
} // namespace

extern "C" JNIEXPORT jint JNICALL
Java_io_linguaspace_player_TextBridge_tick(JNIEnv* env, jobject, jstring path, jobject frame) {
    // The caller schedules this only on the current guest's UnityMain queue.
    static Unity api{};
    auto file = env->GetStringUTFChars(path, nullptr);
    if (!file) return -1;
    const int status = api.prepare(file);
    env->ReleaseStringUTFChars(path, file);
    if (status) return status;
    const auto cls = env->GetObjectClass(frame);
    auto visit = env->GetMethodID(cls, "visit", "(IILjava/lang/String;)Ljava/lang/String;");
    auto committed = env->GetMethodID(cls, "committed", "(I)V");
    auto glyphs = env->GetMethodID(cls, "glyphs", "(I)V");
    if (!visit || !committed || !glyphs) return -11;
    return api.apply(env, frame, visit, committed, glyphs);
}
