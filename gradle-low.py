"""Run the Windows Gradle workspace on the 9950X3D's non-V-Cache CCD."""

import ctypes
from ctypes import wintypes
import os
from pathlib import Path
import subprocess
import sys


class CacheDescriptor(ctypes.Structure):
    _fields_ = [
        ("level", ctypes.c_ubyte),
        ("associativity", ctypes.c_ubyte),
        ("line_size", wintypes.WORD),
        ("size", wintypes.DWORD),
        ("cache_type", wintypes.DWORD),
    ]


class ProcessorInfo(ctypes.Structure):
    class Detail(ctypes.Union):
        _fields_ = [("cache", CacheDescriptor), ("reserved", ctypes.c_uint64 * 2)]

    _fields_ = [
        ("processor_mask", ctypes.c_size_t),
        ("relationship", wintypes.DWORD),
        ("detail", Detail),
    ]


def restrict_process():
    kernel = ctypes.WinDLL("kernel32", use_last_error=True)
    processor_info = kernel.GetLogicalProcessorInformation
    processor_info.argtypes = [ctypes.POINTER(ProcessorInfo), ctypes.POINTER(wintypes.DWORD)]
    processor_info.restype = wintypes.BOOL
    kernel.GetCurrentProcess.restype = wintypes.HANDLE
    kernel.SetProcessAffinityMask.argtypes = [wintypes.HANDLE, ctypes.c_size_t]
    kernel.SetPriorityClass.argtypes = [wintypes.HANDLE, wintypes.DWORD]

    size = wintypes.DWORD()
    processor_info(None, ctypes.byref(size))
    if ctypes.get_last_error() != 122:  # ERROR_INSUFFICIENT_BUFFER
        raise ctypes.WinError(ctypes.get_last_error())
    entries = (ProcessorInfo * (size.value // ctypes.sizeof(ProcessorInfo)))()
    if not processor_info(entries, ctypes.byref(size)):
        raise ctypes.WinError(ctypes.get_last_error())

    # RelationCache is 2. The 9950X3D has 32 MiB on CCD1 and 96 MiB on CCD0.
    l3_masks = {
        entry.detail.cache.size: entry.processor_mask
        for entry in entries
        if entry.relationship == 2 and entry.detail.cache.level == 3
    }
    mib = 1024 * 1024
    if set(l3_masks) != {32 * mib, 96 * mib}:
        raise RuntimeError(f"Expected 32 MiB and 96 MiB L3 domains, found {l3_masks}")
    ccd1, ccd0 = l3_masks[32 * mib], l3_masks[96 * mib]
    if ccd1 & ccd0 or ccd1.bit_count() != 16 or ccd0.bit_count() != 16:
        raise RuntimeError(f"Unexpected 9950X3D CPU masks: {ccd1:#x}, {ccd0:#x}")

    process = kernel.GetCurrentProcess()
    if not kernel.SetProcessAffinityMask(process, ccd1):
        raise ctypes.WinError(ctypes.get_last_error())
    idle_priority_class = 0x40
    if not kernel.SetPriorityClass(process, idle_priority_class):
        raise ctypes.WinError(ctypes.get_last_error())
    return ccd1


def main(args):
    mask = restrict_process()
    print(f"CCD1 mask {mask:#010x} | Idle priority | 1 Gradle worker", flush=True)
    if args == ["--check-host"]:
        return 0

    root = Path(__file__).resolve().parent
    java_home = Path(os.environ.get("MLDBKPT_JAVA_HOME", r"C:\Program Files\Zulu\zulu-25"))
    java = java_home / "bin" / "java.exe"
    if not java.is_file() or not (java_home / "bin" / "javac.exe").is_file():
        raise RuntimeError(f"Set MLDBKPT_JAVA_HOME to a JDK 25 installation, checked {java_home}")
    env = {**os.environ, "JAVA_HOME": str(java_home)}
    wrapper = root / "gradle" / "wrapper" / "gradle-wrapper.jar"
    return subprocess.call(
        [str(java), "-Xmx128m", "-XX:ActiveProcessorCount=4", "--enable-native-access=ALL-UNNAMED",
         "-classpath", str(wrapper),
         "org.gradle.wrapper.GradleWrapperMain", "--configure-on-demand", *args],
        cwd=root,
        env=env,
        stdin=subprocess.DEVNULL,
        stdout=sys.stdout,
        stderr=sys.stderr,
        creationflags=subprocess.CREATE_NO_WINDOW | subprocess.IDLE_PRIORITY_CLASS,
    )


if __name__ == "__main__":
    if os.name != "nt" or ctypes.sizeof(ctypes.c_size_t) != 8:
        sys.exit("This launcher requires 64-bit Windows.")
    try:
        sys.exit(main(sys.argv[1:]))
    except (OSError, RuntimeError) as error:
        sys.exit(str(error))
