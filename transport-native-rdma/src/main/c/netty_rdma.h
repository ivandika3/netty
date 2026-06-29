/*
 * Copyright 2025 The Netty Project
 *
 * The Netty Project licenses this file to you under the Apache License,
 * version 2.0 (the "License"); you may not use this file except in compliance
 * with the License. You may obtain a copy of the License at:
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations
 * under the License.
 */
#ifndef NETTY_RDMA_H_
#define NETTY_RDMA_H_

// Allow to compile on systems without RDMA headers by providing minimal stubs.
// When built on a system with libibverbs/librdmacm installed, the real headers
// will be used instead.

#define _GNU_SOURCE
#include <jni.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <errno.h>
#include <unistd.h>
#include <fcntl.h>
#include <sys/eventfd.h>

#ifdef NETTY_RDMA_BUILD_STATIC
#define NETTY_JNI_UTIL_BUILD_STATIC
#endif

#define NATIVE_CLASSNAME "io/netty/channel/rdma/Native"
#define STATICALLY_CLASSNAME "io/netty/channel/rdma/NativeStaticallyReferencedJniMethods"
#define LIBRARYNAME "netty_transport_native_rdma"

#endif // NETTY_RDMA_H_
