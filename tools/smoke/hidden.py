"""Run only our isolated test client on a fresh, never activated Windows desktop."""
import ctypes as c,ctypes.wintypes as w,os,subprocess,uuid
def run(args,cwd,timeout=125):
 u=c.WinDLL('user32',use_last_error=True);k=c.WinDLL('kernel32',use_last_error=True)
 class SI(c.Structure):
  _fields_=[('cb',w.DWORD),('reserved',w.LPWSTR),('desktop',w.LPWSTR),('title',w.LPWSTR)]+[(n,w.DWORD) for n in 'x y width height cx cy fill flags'.split()]+[('show',w.WORD),('cb2',w.WORD),('res2',c.c_void_p),('stdin',w.HANDLE),('stdout',w.HANDLE),('stderr',w.HANDLE)]
 class PI(c.Structure):
  _fields_=[('proc',w.HANDLE),('thread',w.HANDLE),('pid',w.DWORD),('tid',w.DWORD)]
 name='LMT_test_'+uuid.uuid4().hex
 u.CreateDesktopW.restype=w.HANDLE
 desk=u.CreateDesktopW(name,None,None,0,0x000f01ff,None)
 if not desk:raise c.WinError(c.get_last_error())
 import msvcrt
 try:
  with open(cwd/'stdout.log','wb') as log,open(os.devnull,'rb') as null:
   s=SI();s.cb=c.sizeof(s);s.desktop=name;s.flags=0x101;s.show=0
   s.stdout=s.stderr=msvcrt.get_osfhandle(log.fileno());s.stdin=msvcrt.get_osfhandle(null.fileno())
   for h in (s.stdout,s.stdin):os.set_handle_inheritable(h,True)
   p=PI();cmd=c.create_unicode_buffer(subprocess.list2cmdline(args))
   if not k.CreateProcessW(str(args[0]),cmd,None,None,True,0x08000040,None,str(cwd),c.byref(s),c.byref(p)):raise c.WinError(c.get_last_error())
   handle=w.HANDLE(p.proc);k.CloseHandle(w.HANDLE(p.thread))
   print('isolated child',p.pid,flush=True)
   if k.WaitForSingleObject(handle,timeout*1000)==258:
    # Only this newly created process, never a launcher or a player instance.
    k.TerminateProcess(handle,124);k.WaitForSingleObject(handle,5000)
   result=w.DWORD();k.GetExitCodeProcess(handle,c.byref(result));k.CloseHandle(handle)
   return result.value
 finally:u.CloseDesktop(w.HANDLE(desk))
