// Part of the Unity adapter, called only on UnityMain. No persistent object
// pointers. A font's own fallback list owns the dynamic asset once appended.
#pragma once

struct TmpFonts : Api {
    Ref (*object_new)(Ref){};
    Ref (*string_new)(const char*){};
    Ref (*method_get_return_type)(Ref){};
    Ref (*class_from_type)(Ref){};
    Ref font{}, asset{}, ctor{}, create{}, has{}, getList{}, setList{};
    bool probed = false;

    void prepareFonts(void* handle) {
        if (probed) return;
        probed = true;
#define OPTIONAL(name) name = reinterpret_cast<decltype(name)>(dlsym(handle, "il2cpp_" #name))
        OPTIONAL(object_new);
        OPTIONAL(string_new);
        OPTIONAL(method_get_return_type);
        OPTIONAL(class_from_type);
#undef OPTIONAL
        font = type("UnityEngine.TextRenderingModule.dll", "UnityEngine", "Font");
        asset = type("Unity.TextMeshPro.dll", "TMPro", "TMP_FontAsset");
        if (!font || !asset) return;
        ctor = overload(font, ".ctor", "System.String");
        create = overload(asset, "CreateFontAsset", "UnityEngine.Font");
        has = overload(asset, "HasCharacter", "System.Char", 3);
        getList = class_get_method_from_name(asset, "get_fallbackFontAssetTable", 0);
        setList = class_get_method_from_name(asset, "set_fallbackFontAssetTable", 1);
    }

    bool call(Ref method, Ref obj, Ref arg = nullptr) const {
        if (!method || !obj) return false;
        Ref exception = nullptr;
        void* args[] = {arg};
        runtime_invoke(method, obj, arg ? args : nullptr, &exception);
        return !exception;
    }

    bool covers(Ref face, Ref text) const {
        bool search = true, add = true;
        auto chars = string_chars(text);
        const auto size = string_length(text);
        for (int i = 0; i < size; ++i) {
            jchar c = chars[i];
            if (c < 0x3400 || c > 0x9fff) continue;
            void* args[] = {&c, &search, &add};
            auto found = invoke(has, face, args);
            if (!found || !*static_cast<bool*>(object_unbox(found))) return false;
        }
        return true;
    }

    Ref newAsset(const char* path) const {
        if (access(path, R_OK) != 0) return nullptr;
        auto source = object_new(font);
        auto filename = string_new(path);
        if (!filename || !call(ctor, source, filename)) return nullptr;
        void* args[] = {source};
        return invoke(create, nullptr, args);
    }

    int ensureGlyphs(void* handle, Ref label, Ref text) {
        prepareFonts(handle);
        if (!font || !asset || !object_new || !string_new) return -20;
        auto getFont = class_get_method_from_name(object_get_class(label), "get_font", 0);
        auto primary = invoke(getFont, label);
        if (!primary) return -21;
        if (!has) return -22;
        if (covers(primary, text)) return 1;
        if (!ctor) return -23;
        if (!create) return -24;
        if (!getList) return -25;
        auto list = invoke(getList, primary);
        if (!list && setList && method_get_return_type && class_from_type) {
            auto cls = class_from_type(method_get_return_type(getList));
            if (cls) {
                auto instance = object_new(cls);
                if (call(class_get_method_from_name(cls, ".ctor", 0), instance) &&
                    call(setList, primary, instance)) list = invoke(getList, primary);
            }
        }
        if (!list) return -26;
        auto append = class_get_method_from_name(object_get_class(list), "Add", 1);
        if (!append) return -27;
        for (const char* path : {"/system/fonts/DroidSansChinese.ttf",
                                 "/system/fonts/NotoSansCJK-Regular.ttc",
                                 "/system/fonts/DroidSansFallback.ttf"}) {
            auto fallback = newAsset(path);
            if (!fallback || !covers(fallback, text)) continue;
            if (!call(append, list, fallback)) return -28;
            return covers(primary, text) ? 2 : -29;
        }
        return -30;
    }
};
