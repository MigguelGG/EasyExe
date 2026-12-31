// Freestanding PE32+ console fixture. The child exits with an unusual code so
// that a successful CreateProcess alone cannot pass the test.
typedef unsigned long DWORD;
typedef unsigned short WCHAR;
typedef void *HANDLE;
typedef struct {
    DWORD cb;
    WCHAR *reserved, *desktop, *title;
    DWORD x, y, xsize, ysize, charsX, charsY, fill, flags;
    unsigned short show, reservedSize;
    void *reservedPtr;
    HANDLE in, out, err;
} STARTUPINFO;
typedef struct { HANDLE process, thread; DWORD pid, tid; } PROCESS_INFORMATION;
#define WIN __declspec(dllimport)
WIN WCHAR *GetCommandLineW(void);
WIN DWORD GetModuleFileNameW(HANDLE, WCHAR *, DWORD);
WIN int CreateProcessW(WCHAR *, WCHAR *, void *, void *, int, DWORD, void *, WCHAR *,
                       STARTUPINFO *, PROCESS_INFORMATION *);
WIN DWORD WaitForSingleObject(HANDLE, DWORD);
WIN int GetExitCodeProcess(HANDLE, DWORD *);
WIN int CloseHandle(HANDLE);
WIN HANDLE GetStdHandle(DWORD);
WIN int WriteFile(HANDLE, const void *, DWORD, DWORD *, void *);
WIN __declspec(noreturn) void ExitProcess(DWORD);

void entry(void)
{
    static WCHAR path[512], command[] = L"probe.exe /child";
    static STARTUPINFO si;
    PROCESS_INFORMATION pi;
    DWORD code, written;
    static const char text[] = "easyexe-child-x64/1 exit=83\n";
    WCHAR *cmd = GetCommandLineW();
    for (int i = 0; command[i] == cmd[i]; ++i)
        if (!command[i]) ExitProcess(83);
    DWORD n = GetModuleFileNameW(0, path, 512);
    si.cb = sizeof(si);
    if (!n || n >= 512 || !CreateProcessW(path, command, 0, 0, 0, 0, 0, 0, &si, &pi)) ExitProcess(2);
    CloseHandle(pi.thread);
    int ok = !WaitForSingleObject(pi.process, 8000) &&
             GetExitCodeProcess(pi.process, &code) && code == 83;
    CloseHandle(pi.process);
    if (!ok) ExitProcess(3);
    if (!WriteFile(GetStdHandle(-11), text, sizeof(text)-1, &written, 0) ||
        written != sizeof(text)-1) ExitProcess(4);
    ExitProcess(0);
}
