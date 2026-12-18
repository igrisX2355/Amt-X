// Portable launcher: Windows APIs only, statically linked CRT, no installation.
#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>
#include <setupapi.h>
#include <shlobj.h>
#include <shellapi.h>
#include <bcrypt.h>
#include <sddl.h>
#include <filesystem>
#include <fstream>
#include <string>
#include <vector>
#include <set>
#include <stdexcept>
#include <array>
#include "manifest.h"
namespace fs = std::filesystem;
struct Handle {
    HANDLE value;
    explicit Handle(HANDLE v = nullptr) : value(v) {}
    ~Handle() { if (value && value != INVALID_HANDLE_VALUE) CloseHandle(value); }
    Handle(const Handle&) = delete;
    Handle& operator=(const Handle&) = delete;
};
void require(bool condition, const char* message) { if (!condition) throw std::runtime_error(message); }
void directory(const fs::path& p) {
    std::error_code ec;
    fs::create_directory(p, ec);
    DWORD flags = GetFileAttributesW(p.c_str());
    require(flags != INVALID_FILE_ATTRIBUTES && (flags & FILE_ATTRIBUTE_DIRECTORY) && !(flags & FILE_ATTRIBUTE_REPARSE_POINT), "Cannot create a safe portable cache directory.");
}
fs::path safe_target(const fs::path& root, const wchar_t* relative) {
    fs::path rel(relative);
    require(!rel.empty() && !rel.has_root_path(), "Invalid embedded path.");
    fs::path dir = root;
    for (const auto& part : rel.parent_path()) {
        require(part != L"." && part != L"..", "Invalid embedded path component.");
        dir /= part;
        directory(dir);
    }
    fs::path target = root / rel;
    DWORD flags = GetFileAttributesW(target.c_str());
    require(flags == INVALID_FILE_ATTRIBUTES || !(flags & (FILE_ATTRIBUTE_REPARSE_POINT | FILE_ATTRIBUTE_DIRECTORY)), "Unsafe portable cache file.");
    return target;
}
std::string sha256(const fs::path& path) {
    Handle file(CreateFileW(path.c_str(), GENERIC_READ, FILE_SHARE_READ, nullptr, OPEN_EXISTING, FILE_FLAG_SEQUENTIAL_SCAN | FILE_FLAG_OPEN_REPARSE_POINT, nullptr));
    require(file.value != INVALID_HANDLE_VALUE, "Cannot read a portable app file.");
    BY_HANDLE_FILE_INFORMATION fileInfo{};
    require(GetFileInformationByHandle(file.value, &fileInfo) && !(fileInfo.dwFileAttributes & (FILE_ATTRIBUTE_DIRECTORY | FILE_ATTRIBUTE_REPARSE_POINT)), "Unsafe portable app file.");
    BCRYPT_ALG_HANDLE algorithm = nullptr;
    BCRYPT_HASH_HANDLE hash = nullptr;
    require(BCryptOpenAlgorithmProvider(&algorithm, BCRYPT_SHA256_ALGORITHM, nullptr, 0) >= 0, "SHA-256 provider unavailable.");
    NTSTATUS status = BCryptCreateHash(algorithm, &hash, nullptr, 0, nullptr, 0, 0);
    if (status < 0) { BCryptCloseAlgorithmProvider(algorithm, 0); throw std::runtime_error("SHA-256 initialization failed."); }
    std::array<unsigned char, 65536> buffer{};
    DWORD bytes = 0;
    bool okay = true;
    while (true) {
        if (!ReadFile(file.value, buffer.data(), static_cast<DWORD>(buffer.size()), &bytes, nullptr)) { okay = false; break; }
        if (!bytes) break;
        if (BCryptHashData(hash, buffer.data(), bytes, 0) < 0) { okay = false; break; }
    }
    std::array<unsigned char, 32> digest{};
    okay = okay && BCryptFinishHash(hash, digest.data(), static_cast<ULONG>(digest.size()), 0) >= 0;
    BCryptDestroyHash(hash);
    BCryptCloseAlgorithmProvider(algorithm, 0);
    require(okay, "Portable app SHA-256 verification failed.");
    std::string result;
    for (auto b : digest) { result += "0123456789abcdef"[b >> 4]; result += "0123456789abcdef"[b & 15]; }
    return result;
}
void verify(const fs::path& root) {
    directory(root);
    std::set<std::wstring> expected;
    for (const auto& file : files) expected.insert(fs::path(file.path).generic_wstring());
    for (const auto& entry : fs::recursive_directory_iterator(root)) {
        DWORD flags = GetFileAttributesW(entry.path().c_str());
        require(flags != INVALID_FILE_ATTRIBUTES && !(flags & FILE_ATTRIBUTE_REPARSE_POINT), "Unsafe portable cache entry.");
        if (!(flags & FILE_ATTRIBUTE_DIRECTORY))
            require(expected.count(entry.path().lexically_relative(root).generic_wstring()) == 1, "Unexpected file in portable cache.");
    }
    for (const auto& file : files) {
        fs::path target = safe_target(root, file.path);
        require(fs::file_size(target) == file.bytes && sha256(target) == file.sha256, "Portable cache is incomplete or modified. Close Amt-X and remove its cache folder before retrying.");
    }
}
struct Extraction { fs::path root; std::set<size_t> extracted; };
UINT CALLBACK cabinet_callback(PVOID context, UINT notification, UINT_PTR param1, UINT_PTR) {
    auto* state = static_cast<Extraction*>(context);
    try {
        if (notification == SPFILENOTIFY_FILEINCABINET) {
            auto* info = reinterpret_cast<FILE_IN_CABINET_INFO_W*>(param1);
            size_t index = 0;
            for (; index < std::size(files); ++index) if (std::wstring(info->NameInCabinet) == files[index].cabName) break;
            require(index < std::size(files) && state->extracted.insert(index).second, "Unexpected cabinet entry.");
            require(info->FileSize == files[index].bytes, "Unexpected cabinet entry size.");
            std::wstring target = safe_target(state->root, files[index].path).wstring();
            require(target.size() < MAX_PATH, "Portable cache path exceeds Windows cabinet limits.");
            require(wcscpy_s(info->FullTargetName, target.c_str()) == 0, "Portable cache path is too long.");
            return FILEOP_DOIT;
        }
        if (notification == SPFILENOTIFY_FILEEXTRACTED) return reinterpret_cast<FILEPATHS_W*>(param1)->Win32Error;
        if (notification == SPFILENOTIFY_NEEDNEWCABINET) return ERROR_INVALID_DATA;
        return NO_ERROR;
    } catch (...) { SetLastError(ERROR_INVALID_DATA); return FILEOP_ABORT; }
}
void extract(const fs::path& staging) {
    HRSRC resource = FindResourceW(nullptr, MAKEINTRESOURCEW(101), RT_RCDATA);
    require(resource != nullptr, "Embedded payload missing.");
    HGLOBAL loaded = LoadResource(nullptr, resource);
    const void* data = LockResource(loaded);
    DWORD size = SizeofResource(nullptr, resource);
    require(data && size, "Embedded payload is empty.");
    fs::path cabinet = staging / L"payload.cab";
    {
        Handle output(CreateFileW(cabinet.c_str(), GENERIC_WRITE, 0, nullptr, CREATE_NEW, FILE_ATTRIBUTE_NORMAL, nullptr));
        require(output.value != INVALID_HANDLE_VALUE, "Cannot create portable payload cache.");
        DWORD written = 0;
        require(WriteFile(output.value, data, size, &written, nullptr) && written == size && FlushFileBuffers(output.value), "Cannot write portable payload cache.");
    }
    Extraction context{staging, {}};
    BOOL okay = SetupIterateCabinetW(cabinet.c_str(), 0, cabinet_callback, &context);
    require(okay && context.extracted.size() == std::size(files), "Portable payload extraction failed.");
    require(DeleteFileW(cabinet.c_str()), "Cannot remove temporary payload cabinet.");
    verify(staging);
}
std::wstring quote(const std::wstring& value) {
    std::wstring result = L"\"";
    size_t slashes = 0;
    for (wchar_t ch : value) {
        if (ch == L'\\') { ++slashes; continue; }
        if (ch == L'\"') { result.append(slashes * 2 + 1, L'\\'); result += ch; }
        else { result.append(slashes, L'\\'); result += ch; }
        slashes = 0;
    }
    result.append(slashes * 2, L'\\'); result += L'\"';
    return result;
}
int WINAPI wWinMain(HINSTANCE, HINSTANCE, PWSTR, int) {
    bool verifyOnly = false;
    fs::path stage;
    try {
        int argc = 0;
        LPWSTR* argv = CommandLineToArgvW(GetCommandLineW(), &argc);
        require(argv != nullptr, "Cannot read command arguments.");
        std::vector<std::wstring> args;
        for (int i = 1; i < argc; ++i) args.emplace_back(argv[i]);
        LocalFree(argv);
        verifyOnly = args.size() == 1 && args[0] == L"--amtx-portable-verify-only";
        PWSTR local = nullptr;
        require(SUCCEEDED(SHGetKnownFolderPath(FOLDERID_LocalAppData, 0, nullptr, &local)), "Local application cache unavailable.");
        fs::path base(local); CoTaskMemFree(local);
        base /= L"Amt-X-portable"; directory(base);
        fs::path cache = base / cache_id;
        HANDLE tokenRaw = nullptr;
        require(OpenProcessToken(GetCurrentProcess(), TOKEN_QUERY, &tokenRaw), "Cannot identify portable cache owner.");
        Handle token(tokenRaw);
        DWORD tokenBytes = 0;
        GetTokenInformation(token.value, TokenUser, nullptr, 0, &tokenBytes);
        std::vector<unsigned char> tokenData(tokenBytes);
        require(GetTokenInformation(token.value, TokenUser, tokenData.data(), tokenBytes, &tokenBytes), "Cannot read portable cache owner.");
        LPWSTR sid = nullptr;
        require(ConvertSidToStringSidW(reinterpret_cast<TOKEN_USER*>(tokenData.data())->User.Sid, &sid), "Cannot name portable cache owner.");
        std::wstring mutexName = L"Global\\AmtXPortable-" + std::wstring(sid) + L"-" + payload_id;
        LocalFree(sid);
        Handle mutex(CreateMutexW(nullptr, FALSE, mutexName.c_str()));
        require(mutex.value != nullptr, "Cannot lock portable cache.");
        DWORD wait = WaitForSingleObject(mutex.value, 300000);
        require(wait == WAIT_OBJECT_0 || wait == WAIT_ABANDONED, "Timed out waiting for portable cache.");
        // An abandoned or incomplete staging directory is never reused.
        if (!fs::exists(cache)) {
            stage = base / (std::wstring(cache_id) + L"-stg-" + std::to_wstring(GetCurrentProcessId()) + L"-" + std::to_wstring(GetTickCount64()));
            require(!fs::exists(stage), "Portable staging path already exists.");
            directory(stage);
            extract(stage);
            fs::rename(stage, cache); stage.clear();
        }
        verify(cache);
        require(ReleaseMutex(mutex.value), "Cannot release portable cache lock.");
        if (verifyOnly) return 0;
        fs::path executable = cache / L"Amt-X.exe";
        std::wstring command = quote(executable.wstring());
        for (const auto& arg : args) command += L" " + quote(arg);
        Handle job(CreateJobObjectW(nullptr, nullptr));
        require(job.value != nullptr, "Cannot create application process scope.");
        JOBOBJECT_EXTENDED_LIMIT_INFORMATION limits{};
        limits.BasicLimitInformation.LimitFlags = JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE;
        require(SetInformationJobObject(job.value, JobObjectExtendedLimitInformation, &limits, sizeof(limits)), "Cannot configure application process scope.");
        STARTUPINFOW startup{}; startup.cb = sizeof(startup);
        PROCESS_INFORMATION process{};
        require(CreateProcessW(executable.c_str(), command.data(), nullptr, nullptr, FALSE, CREATE_SUSPENDED, nullptr, nullptr, &startup, &process), "Cannot start bundled Amt-X application.");
        Handle child(process.hProcess), thread(process.hThread);
        if (!AssignProcessToJobObject(job.value, child.value)) { TerminateProcess(child.value, 1); throw std::runtime_error("Cannot contain bundled application process."); }
        require(ResumeThread(thread.value) != static_cast<DWORD>(-1), "Cannot resume bundled application.");
        require(WaitForSingleObject(child.value, INFINITE) == WAIT_OBJECT_0, "Cannot wait for bundled application.");
        DWORD result = 1;
        require(GetExitCodeProcess(child.value, &result), "Cannot read application exit status.");
        return static_cast<int>(result);
    } catch (const std::exception& error) {
        DWORD code = GetLastError();
        if (!stage.empty()) { std::error_code ec; fs::remove_all(stage, ec); }
        std::string text = std::string(error.what()) + "\nWindows error: " + std::to_string(code) + "\n";
        HANDLE diagnostic = GetStdHandle(STD_ERROR_HANDLE);
        if (diagnostic && diagnostic != INVALID_HANDLE_VALUE) {
            DWORD written = 0;
            WriteFile(diagnostic, text.data(), static_cast<DWORD>(text.size()), &written, nullptr);
        }
        if (!verifyOnly) MessageBoxA(nullptr, text.c_str(), "Amt-X portable launch failed", MB_OK | MB_ICONERROR);
        return 1;
    }
}
