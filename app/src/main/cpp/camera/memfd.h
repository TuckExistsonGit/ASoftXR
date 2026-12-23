// SPDX-License-Identifier: MIT
// memfd_create for ring.c: Android's libc declares it from API 30 on, the app starts at 29. The engine uses the same call.
#pragma once
#include <sys/syscall.h>
#include <unistd.h>
#ifndef MFD_CLOEXEC
#define MFD_CLOEXEC 1u
#endif
#if __ANDROID_API__ < 30
static inline int memfd_create(const char *name, unsigned flags) { return (int)syscall(__NR_memfd_create, name, flags); }
#endif
