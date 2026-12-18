package dev.ide.adbcompanion;

// Runs in the process Shizuku starts as the shell user (see ShellInstallerService).
interface IShellInstaller {
    // Shizuku's reserved transaction for ending a user service.
    void destroy() = 16777114;

    // Streams [apk] (of [size] bytes) into `cmd package install` with [args]; returns what it printed.
    String install(in ParcelFileDescriptor apk, long size, String args) = 1;
}
