#include <windows.h>

#include <string>
#include <vector>

namespace {

bool fileExists(const std::wstring& path) {
    DWORD attr = GetFileAttributesW(path.c_str());
    return attr != INVALID_FILE_ATTRIBUTES && (attr & FILE_ATTRIBUTE_DIRECTORY) == 0;
}

bool dirExists(const std::wstring& path) {
    DWORD attr = GetFileAttributesW(path.c_str());
    return attr != INVALID_FILE_ATTRIBUTES && (attr & FILE_ATTRIBUTE_DIRECTORY) != 0;
}

std::wstring parentDir(const std::wstring& path) {
    size_t pos = path.find_last_of(L"\\/");
    if (pos == std::wstring::npos) {
        return L".";
    }
    return path.substr(0, pos);
}

std::wstring getExecutableDir() {
    std::wstring buf(MAX_PATH, L'\0');
    while (true) {
        DWORD len = GetModuleFileNameW(nullptr, buf.data(), static_cast<DWORD>(buf.size()));
        if (len == 0) {
            return L".";
        }
        if (len < buf.size() - 1) {
            buf.resize(len);
            return parentDir(buf);
        }
        buf.resize(buf.size() * 2);
    }
}

std::wstring resolveAppRoot(const std::wstring& exeDir) {
    if (dirExists(exeDir + L"\\app") && dirExists(exeDir + L"\\runtime")) {
        return exeDir;
    }
    std::wstring up = parentDir(exeDir);
    if (dirExists(up + L"\\app")) {
        return up;
    }
    return exeDir;
}

std::wstring resolveNativeDll(const std::wstring& appRoot) {
#if defined(_M_ARM64)
    const wchar_t* preferred = L"\\native\\arm64\\kairo_render_win.dll";
    const wchar_t* fallback = L"\\native\\x64\\kairo_render_win.dll";
#else
    const wchar_t* preferred = L"\\native\\x64\\kairo_render_win.dll";
    const wchar_t* fallback = L"\\native\\arm64\\kairo_render_win.dll";
#endif
    std::wstring candidate = appRoot + preferred;
    if (fileExists(candidate)) {
        return candidate;
    }
    candidate = appRoot + fallback;
    if (fileExists(candidate)) {
        return candidate;
    }
    return appRoot + L"\\kairo_render_win.dll";
}

} // namespace

int WINAPI wWinMain(HINSTANCE, HINSTANCE, PWSTR lpCmdLine, int) {
    const std::wstring exeDir = getExecutableDir();
    const std::wstring appRoot = resolveAppRoot(exeDir);

    std::wstring javaExe = appRoot + L"\\runtime\\bin\\javaw.exe";
    DWORD creationFlags = 0;
    if (!fileExists(javaExe)) {
        javaExe = appRoot + L"\\runtime\\bin\\java.exe";
        creationFlags |= CREATE_NO_WINDOW;
    }

    if (!fileExists(javaExe)) {
        MessageBoxW(
            nullptr,
            L"Bundled Java 17 runtime was not found (expected runtime\\bin\\javaw.exe).",
            L"Kairo Login",
            MB_ICONERROR | MB_OK
        );
        return 1;
    }

    const std::wstring nativeDll = resolveNativeDll(appRoot);
    std::wstring cmdLine = L"\"" + javaExe + L"\"";
    cmdLine += L" \"-Dkairo.windows.nativeLib=" + nativeDll + L"\"";
    cmdLine += L" -cp \"" + appRoot + L"\\app\\libs\\*\"";
    cmdLine += L" dev.kairo.platform.windows.KairoWindowsApplication";
    cmdLine += L" --dir \"" + appRoot + L"\\app\"";
    cmdLine += L" --title \"Kairo Login\"";
    cmdLine += L" --app-id kairo-login";
    cmdLine += L" --no-watch";

    if (lpCmdLine != nullptr && *lpCmdLine != L'\0') {
        cmdLine += L" ";
        cmdLine += lpCmdLine;
    }

    std::vector<wchar_t> cmdBuffer(cmdLine.begin(), cmdLine.end());
    cmdBuffer.push_back(L'\0');

    STARTUPINFOW si{};
    si.cb = sizeof(si);
    PROCESS_INFORMATION pi{};

    BOOL started = CreateProcessW(
        javaExe.c_str(),
        cmdBuffer.data(),
        nullptr,
        nullptr,
        FALSE,
        creationFlags,
        nullptr,
        appRoot.c_str(),
        &si,
        &pi
    );

    if (!started) {
        MessageBoxW(
            nullptr,
            L"Failed to start Kairo Login native desktop process.",
            L"Kairo Login",
            MB_ICONERROR | MB_OK
        );
        return 1;
    }

    WaitForSingleObject(pi.hProcess, INFINITE);
    DWORD exitCode = 0;
    GetExitCodeProcess(pi.hProcess, &exitCode);
    CloseHandle(pi.hThread);
    CloseHandle(pi.hProcess);
    return static_cast<int>(exitCode);
}
