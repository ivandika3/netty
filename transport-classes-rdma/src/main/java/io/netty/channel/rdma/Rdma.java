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
package io.netty.channel.rdma;

import io.netty.channel.unix.Buffer;
import io.netty.util.internal.PlatformDependent;
import io.netty.util.internal.SystemPropertyUtil;
import io.netty.util.internal.logging.InternalLogger;
import io.netty.util.internal.logging.InternalLoggerFactory;

import io.netty.buffer.ByteBuf;
import java.nio.ByteBuffer;

/**
 * Provides information about whether RDMA transport is available and which features are supported.
 */
public final class Rdma {

    private static final Throwable UNAVAILABILITY_CAUSE;
    private static final boolean RDMA_SEND_ZC_SUPPORTED;
    private static final boolean RDMA_REMOTE_ATOMIC_SUPPORTED;

    private static final InternalLogger logger;

    static {
        logger = InternalLoggerFactory.getInstance(Rdma.class);
        Throwable cause = null;
        boolean sendZcSupported = false;
        boolean remoteAtomicSupported = false;

        try {
            if (SystemPropertyUtil.getBoolean("io.netty.transport.noNative", false)) {
                cause = new UnsupportedOperationException(
                        "Native transport was explicit disabled with -Dio.netty.transport.noNative=true");
            } else if (PlatformDependent.javaVersion() < 9) {
                cause = new UnsupportedOperationException("Java 9+ is required");
            } else {
                // Try opening the first available RDMA device
                String[] devices = Native.ibvGetDeviceList();
                if (devices == null || devices.length == 0) {
                    cause = new UnsupportedOperationException(
                            "No RDMA devices found. Ensure RDMA hardware (InfiniBand/RoCE) " +
                            "and drivers (libibverbs) are installed.");
                } else {
                    long contextHandle = 0;
                    try {
                        contextHandle = Native.ibvOpenDevice(devices[0]);
                        if (contextHandle == 0) {
                            cause = new UnsupportedOperationException(
                                    "Failed to open RDMA device: " + devices[0]);
                        } else {
                            int[] attrs = Native.ibvQueryDevice(contextHandle);
                            if (attrs != null && attrs.length >= 3) {
                                // attrs[0] = device_cap_flags
                                // Check for IBV_DEVICE_MEM_MGT_EXTENSIONS (bit for atomic ops)
                                // and other capabilities
                            }
                            logger.debug("RDMA device {} opened successfully", devices[0]);
                        }
                    } finally {
                        if (contextHandle != 0) {
                            Native.ibvCloseDevice(contextHandle);
                        }
                    }
                }
            }
        } catch (Throwable t) {
            cause = t;
        }

        UNAVAILABILITY_CAUSE = cause;
        RDMA_SEND_ZC_SUPPORTED = sendZcSupported;
        RDMA_REMOTE_ATOMIC_SUPPORTED = remoteAtomicSupported;

        if (cause != null) {
            if (logger.isDebugEnabled()) {
                logger.debug("RDMA transport not available: {}", cause.getMessage());
            }
        } else {
            if (logger.isDebugEnabled()) {
                logger.debug("RDMA transport is available");
            }
        }
    }

    public static boolean isAvailable() {
        return UNAVAILABILITY_CAUSE == null;
    }

    public static void ensureAvailability() {
        if (UNAVAILABILITY_CAUSE != null) {
            throw (Error) new UnsatisfiedLinkError(
                    "failed to load the required native library").initCause(UNAVAILABILITY_CAUSE);
        }
    }

    public static Throwable unavailabilityCause() {
        return UNAVAILABILITY_CAUSE;
    }

    static boolean isSendZcSupported() {
        return RDMA_SEND_ZC_SUPPORTED;
    }

    static boolean isRemoteAtomicSupported() {
        return RDMA_REMOTE_ATOMIC_SUPPORTED;
    }

    static long memoryAddress(ByteBuffer buffer) {
        return Buffer.memoryAddress(buffer);
    }

    static long memoryAddress(ByteBuf buffer) {
        if (buffer.hasMemoryAddress()) {
            return buffer.memoryAddress();
        }
        // Use internalNioBuffer to reduce object creation.
        ByteBuffer byteBuffer = buffer.internalNioBuffer(0, buffer.capacity());
        return Buffer.memoryAddress(byteBuffer) + byteBuffer.position();
    }

    private Rdma() {
    }
}
