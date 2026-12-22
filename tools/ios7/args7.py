# every argument register a kernel call reads today that iOS 7's own wrapper cannot have set: prints the new prototype of each call iOS 7 uses with >=3 args for review,
# and marks those whose argument count grew since xnu-2422 (known list: counts from the iOS 7 man pages / headers below)
import re,sys
OLD={'gettimeofday':2,'bsdthread_register':6,'sigreturn':2,'gethostuuid':2,'csops':4,'csops_audittoken':5,'proc_info':6,'posix_spawn':5,'bsdthread_create':5,'bsdthread_terminate':4,'workq_kernreturn':4,'kevent64':7,'kevent':6,
'sigaction':3,'thread_selfid':0,'ledger':4,'iopolicysys':3,'process_policy':7,'memorystatus_control':5,'fsgetpath':4,'getattrlist':5,'setattrlist':5,'openbyid_np':3,'searchfs':6,'exchangedata':3,'fsctl':4,'ffsctl':4,'copyfile':4,
'audit_session_self':0,'audit_session_join':1,'audit_session_port':2,'fileport_makeport':2,'fileport_makefd':1,'pid_suspend':1,'pid_resume':1,'kas_info':3,'guarded_open_np':5,'guarded_close_np':2,'guarded_kqueue_np':2,'change_fdguard_np':6,
'connectx':8,'disconnectx':3,'peeloff':2,'socket_delegate':4,'telemetry':2,'proc_uuid_policy':5,'memorystatus_get_level':1,'shared_region_check_np':1,'vm_pressure_monitor':3,'__semwait_signal':6,'sendfile':6,'getfsstat64':3,'mmap':6,'mprotect':3,
'psynch_mutexwait':5,'psynch_mutexdrop':5,'psynch_cvbroad':7,'psynch_cvsignal':8,'psynch_cvwait':8,'psynch_rw_rdlock':5,'psynch_rw_wrlock':5,'psynch_rw_unlock':5,'psynch_rw_unlock2':5,'psynch_cvclrprepost':7,'aio_suspend':3,'lio_listio':4,'sem_open':4,'shm_open':3,
'getdirentries64':4,'identitysvc':2,'__pthread_canceled':1,'__pthread_markcancel':1,'__pthread_kill':2,'reboot':2,'waitid':4,'necp':0,'initgroups':3,'fsync':1,'msync':3,'minherit':3,'execve':3,'__mac_syscall':3,'sysctl':6,'__sysctl':6,'crossarch_trap':1,'delete':1}
have={int(l.split(' ')[0]) for l in open('/root/ios7/svc.txt') if not l.startswith('99999')}
for l in open(sys.argv[1]+'/bsd/kern/syscalls.master'):
    m=re.match(r'^(\d+)\s+\S+\s+\S+\s+\{\s*(.*?)\(([^)]*)\)',l)
    if not m or int(m[1]) not in have: continue
    n=m[2].split()[-1].lstrip('*'); n=re.sub(r'^sys_','',n); a=[x for x in m[3].split(',') if x.strip() not in('','void')]
    if n in('nosys','enosys'): continue
    if n in OLD:
        if len(a)!=OLD[n]: print('CHANGED',m[1],n,OLD[n],'->',len(a),m[3])
    elif len(a)>=4: print('  look',m[1],n,len(a),m[3][:120])
