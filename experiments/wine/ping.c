__declspec(dllimport) void* GetStdHandle(unsigned);
__declspec(dllimport) int WriteFile(void*, const void*, unsigned, unsigned*, void*);
__declspec(dllimport) __declspec(noreturn) void ExitProcess(unsigned);

void entry(void)
{
    static const char line[] = "easyexe-windows-x64/1\n";
    unsigned n = 0;
    int ok = WriteFile(GetStdHandle(-11), line, sizeof(line)-1, &n, 0);
    ExitProcess(ok && n == sizeof(line)-1 ? 47 : 3);
}
