// Motor nativo de Sin Lag.
//  - Lee memoria y frecuencias de CPU directamente del kernel (/proc, /sys).
//  - Escanea el almacenamiento en paralelo (un hilo por carpeta principal)
//    buscando caché, temporales, APKs sobrantes, carpetas vacías y archivos grandes.
//  - Borra rutas de forma segura (solo dentro del almacenamiento compartido).
//
// Las rutas viajan entre Kotlin y C++ como bytes UTF-8 separados por '\n'
// para no romper nombres con emojis (el "modified UTF-8" de JNI no los soporta).

#include <jni.h>
#include <android/log.h>

#include <dirent.h>
#include <ftw.h>
#include <sys/stat.h>
#include <unistd.h>

#include <algorithm>
#include <cctype>
#include <cstdio>
#include <cstring>
#include <future>
#include <string>
#include <vector>

#define LOG_TAG "SinLagEngine"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

namespace {

constexpr const char* CAT_CACHE = "CACHE";
constexpr const char* CAT_TEMP = "TEMP";
constexpr const char* CAT_APK = "APK";
constexpr const char* CAT_EMPTY = "EMPTY";
constexpr const char* CAT_LARGE = "LARGE";

struct Item {
    const char* cat;
    long long size;
    std::string path;
};

struct ScanCtx {
    long long largeThreshold;
    std::vector<Item> out;
};

std::string lower(const char* s) {
    std::string r(s);
    for (auto& c : r) c = static_cast<char>(std::tolower(static_cast<unsigned char>(c)));
    return r;
}

bool endsWith(const std::string& s, const char* suf) {
    const size_t n = std::strlen(suf);
    return s.size() >= n && s.compare(s.size() - n, n, suf) == 0;
}

bool startsWith(const std::string& s, const char* pre) {
    return s.rfind(pre, 0) == 0;
}

bool isCacheDir(const std::string& l) {
    return l == "cache" || l == ".cache" || l == "caches" || l == ".thumbnails" ||
           l == "lost.dir" || l == ".trash" || l == ".temp" || l == "tmp" || l == ".tmp";
}

bool isTempFile(const std::string& l) {
    static const char* suffixes[] = {".tmp", ".temp", ".log", ".bak", ".dmp", ".old", ".chck"};
    for (auto* s : suffixes)
        if (endsWith(l, s)) return true;
    // Papelera de Android 11+ (archivos que ya enviaste a la papelera).
    return startsWith(l, ".trashed-");
}

long long dirSize(const std::string& path, int depth) {
    if (depth > 40) return 0;
    DIR* d = opendir(path.c_str());
    if (!d) return 0;
    long long total = 0;
    while (dirent* e = readdir(d)) {
        const char* n = e->d_name;
        if (!std::strcmp(n, ".") || !std::strcmp(n, "..")) continue;
        std::string full = path + "/" + n;
        struct stat st {};
        if (lstat(full.c_str(), &st) != 0) continue;
        if (S_ISDIR(st.st_mode))
            total += dirSize(full, depth + 1);
        else if (S_ISREG(st.st_mode))
            total += st.st_size;
    }
    closedir(d);
    return total;
}

void classifyFile(const std::string& full, const std::string& l, long long size, ScanCtx& c) {
    if (isTempFile(l))
        c.out.push_back({CAT_TEMP, size, full});
    else if (endsWith(l, ".apk") || endsWith(l, ".apks") || endsWith(l, ".xapk"))
        c.out.push_back({CAT_APK, size, full});
    else if (size >= c.largeThreshold)
        c.out.push_back({CAT_LARGE, size, full});
}

// Devuelve en `empty` si la carpeta no tenía ninguna entrada.
void scanDir(const std::string& path, int depth, ScanCtx& c, bool& empty) {
    empty = false;
    if (depth > 40) return;
    DIR* d = opendir(path.c_str());
    if (!d) return;
    bool any = false;
    while (dirent* e = readdir(d)) {
        const char* n = e->d_name;
        if (!std::strcmp(n, ".") || !std::strcmp(n, "..")) continue;
        any = true;
        std::string full = path + "/" + n;
        struct stat st {};
        if (lstat(full.c_str(), &st) != 0) continue;
        std::string l = lower(n);
        if (S_ISDIR(st.st_mode)) {
            if (isCacheDir(l)) {
                long long sz = dirSize(full, 0);
                if (sz > 0) c.out.push_back({CAT_CACHE, sz, full});
                continue;
            }
            bool childEmpty = false;
            scanDir(full, depth + 1, c, childEmpty);
            if (childEmpty) c.out.push_back({CAT_EMPTY, 0, full});
        } else if (S_ISREG(st.st_mode)) {
            classifyFile(full, l, st.st_size, c);
        }
    }
    closedir(d);
    empty = !any;
}

// Escaneo de la raíz: cada carpeta principal (DCIM, Download, WhatsApp...)
// se procesa en su propio hilo.
std::vector<Item> scanRoot(const std::string& root, long long largeThreshold) {
    ScanCtx main{largeThreshold, {}};
    std::vector<std::future<ScanCtx>> jobs;

    DIR* d = opendir(root.c_str());
    if (!d) return {};
    while (dirent* e = readdir(d)) {
        const char* n = e->d_name;
        if (!std::strcmp(n, ".") || !std::strcmp(n, "..")) continue;
        std::string full = root + "/" + n;
        struct stat st {};
        if (lstat(full.c_str(), &st) != 0) continue;
        std::string l = lower(n);
        if (S_ISDIR(st.st_mode)) {
            // Android/data y Android/obb pertenecen a cada app: no se tocan.
            if (l == "android") continue;
            if (isCacheDir(l)) {
                long long sz = dirSize(full, 0);
                if (sz > 0) main.out.push_back({CAT_CACHE, sz, full});
                continue;
            }
            jobs.push_back(std::async(std::launch::async, [full, largeThreshold]() {
                ScanCtx c{largeThreshold, {}};
                bool empty = false;
                scanDir(full, 1, c, empty);
                if (empty) c.out.push_back({CAT_EMPTY, 0, full});
                return c;
            }));
        } else if (S_ISREG(st.st_mode)) {
            classifyFile(full, l, st.st_size, main);
        }
    }
    closedir(d);

    for (auto& j : jobs) {
        ScanCtx r = j.get();
        main.out.insert(main.out.end(), std::make_move_iterator(r.out.begin()),
                        std::make_move_iterator(r.out.end()));
    }
    std::sort(main.out.begin(), main.out.end(),
              [](const Item& a, const Item& b) { return a.size > b.size; });
    return std::move(main.out);
}

// --- Borrado seguro --------------------------------------------------------

bool isSafePath(const std::string& p) {
    if (p.find("/..") != std::string::npos) return false;
    if (p.find('\0') != std::string::npos) return false;
    // Debe estar dentro del almacenamiento compartido y no ser la raíz.
    // "/storage/emulated/0/x" tiene al menos 4 barras.
    if (startsWith(p, "/storage/emulated/")) {
        return std::count(p.begin(), p.end(), '/') >= 4 && p.back() != '/';
    }
    if (startsWith(p, "/sdcard/")) {
        return p.size() > 8 && p.back() != '/';
    }
    return false;
}

thread_local long long g_freed = 0;

int removeCb(const char* fpath, const struct stat* sb, int flag, struct FTW*) {
    if (flag == FTW_DP) {
        rmdir(fpath);
    } else {
        long long sz = (sb && S_ISREG(sb->st_mode)) ? sb->st_size : 0;
        if (unlink(fpath) == 0) g_freed += sz;
    }
    return 0;
}

long long removePath(const std::string& p) {
    if (!isSafePath(p)) return 0;
    g_freed = 0;
    nftw(p.c_str(), removeCb, 32, FTW_DEPTH | FTW_PHYS);
    return g_freed;
}

// --- Lectura del kernel ----------------------------------------------------

long long readLongFile(const char* path) {
    FILE* f = std::fopen(path, "r");
    if (!f) return 0;
    long long v = 0;
    if (std::fscanf(f, "%lld", &v) != 1) v = 0;
    std::fclose(f);
    return v;
}

}  // namespace

extern "C" {

// [MemTotal, MemAvailable, Cached, SwapTotal, SwapFree] en kB.
JNIEXPORT jlongArray JNICALL
Java_com_sinlag_app_engine_NativeEngine_memInfo(JNIEnv* env, jobject) {
    jlong vals[5] = {0, 0, 0, 0, 0};
    if (FILE* f = std::fopen("/proc/meminfo", "r")) {
        char key[64];
        long long v;
        char unit[16];
        while (std::fscanf(f, "%63s %lld %15[^\n]", key, &v, unit) >= 2) {
            if (!std::strcmp(key, "MemTotal:")) vals[0] = v;
            else if (!std::strcmp(key, "MemAvailable:")) vals[1] = v;
            else if (!std::strcmp(key, "Cached:")) vals[2] = v;
            else if (!std::strcmp(key, "SwapTotal:")) vals[3] = v;
            else if (!std::strcmp(key, "SwapFree:")) vals[4] = v;
        }
        std::fclose(f);
    }
    jlongArray arr = env->NewLongArray(5);
    env->SetLongArrayRegion(arr, 0, 5, vals);
    return arr;
}

// [núcleos, frecActual0..n-1, frecMax0..n-1] en kHz (0 si no se puede leer).
JNIEXPORT jintArray JNICALL
Java_com_sinlag_app_engine_NativeEngine_cpuInfo(JNIEnv* env, jobject) {
    long n = sysconf(_SC_NPROCESSORS_CONF);
    if (n < 1) n = 1;
    if (n > 64) n = 64;
    std::vector<jint> out(1 + 2 * n, 0);
    out[0] = static_cast<jint>(n);
    char path[128];
    for (long i = 0; i < n; ++i) {
        std::snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%ld/cpufreq/scaling_cur_freq", i);
        out[1 + i] = static_cast<jint>(readLongFile(path));
        std::snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%ld/cpufreq/cpuinfo_max_freq", i);
        out[1 + n + i] = static_cast<jint>(readLongFile(path));
    }
    jintArray arr = env->NewIntArray(static_cast<jsize>(out.size()));
    env->SetIntArrayRegion(arr, 0, static_cast<jsize>(out.size()), out.data());
    return arr;
}

// Devuelve líneas UTF-8 "CATEGORIA\ttamaño\truta\n".
JNIEXPORT jbyteArray JNICALL
Java_com_sinlag_app_engine_NativeEngine_scanJunk(JNIEnv* env, jobject, jstring jroot, jlong largeThreshold) {
    const char* r = env->GetStringUTFChars(jroot, nullptr);
    std::string root(r);
    env->ReleaseStringUTFChars(jroot, r);
    while (root.size() > 1 && root.back() == '/') root.pop_back();

    std::vector<Item> items = scanRoot(root, largeThreshold);
    LOGI("scan %s -> %zu items", root.c_str(), items.size());

    std::string buf;
    buf.reserve(items.size() * 96);
    for (const auto& it : items) {
        if (it.path.find('\n') != std::string::npos || it.path.find('\t') != std::string::npos) continue;
        buf += it.cat;
        buf += '\t';
        buf += std::to_string(it.size);
        buf += '\t';
        buf += it.path;
        buf += '\n';
    }
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(buf.size()));
    env->SetByteArrayRegion(arr, 0, static_cast<jsize>(buf.size()),
                            reinterpret_cast<const jbyte*>(buf.data()));
    return arr;
}

// Recibe rutas UTF-8 separadas por '\n'. Devuelve bytes liberados.
JNIEXPORT jlong JNICALL
Java_com_sinlag_app_engine_NativeEngine_deletePaths(JNIEnv* env, jobject, jbyteArray jpaths) {
    const jsize len = env->GetArrayLength(jpaths);
    std::string all(static_cast<size_t>(len), '\0');
    env->GetByteArrayRegion(jpaths, 0, len, reinterpret_cast<jbyte*>(&all[0]));

    long long freed = 0;
    size_t start = 0;
    while (start < all.size()) {
        size_t end = all.find('\n', start);
        if (end == std::string::npos) end = all.size();
        std::string p = all.substr(start, end - start);
        if (!p.empty()) freed += removePath(p);
        start = end + 1;
    }
    return static_cast<jlong>(freed);
}

}  // extern "C"
