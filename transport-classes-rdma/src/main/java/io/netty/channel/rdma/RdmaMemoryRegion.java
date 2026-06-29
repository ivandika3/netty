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

/**
 * Wraps a registered memory region ({@code ibv_mr}).
 *
 * <p>A memory region must be registered with a protection domain before it can
 * be used for RDMA operations. Registration pins the memory and assigns
 * local (lkey) and remote (rkey) access keys.</p>
 */
final class RdmaMemoryRegion {

    private final long mrHandle;
    private final long addr;
    private final int length;
    private final int lkey;
    private final int rkey;
    private boolean deregistered;

    RdmaMemoryRegion(long mrHandle, long addr, int length, int lkey, int rkey) {
        this.mrHandle = mrHandle;
        this.addr = addr;
        this.length = length;
        this.lkey = lkey;
        this.rkey = rkey;
    }

    /**
     * Registers a memory region with the given protection domain.
     *
     * @param pdHandle    the protection domain handle.
     * @param bufAddr     the buffer address.
     * @param length      the buffer length.
     * @param accessFlags the access flags (e.g. {@code IBV_ACCESS_LOCAL_WRITE}).
     * @return            a new {@link RdmaMemoryRegion}.
     */
    static RdmaMemoryRegion register(long pdHandle, long bufAddr, int length, int accessFlags) {
        long mrHandle = Native.ibvRegMr(pdHandle, bufAddr, length, accessFlags);
        if (mrHandle == 0) {
            throw new IllegalStateException("Failed to register memory region");
        }
        int lkey = Native.ibvMrLkey(mrHandle);
        int rkey = Native.ibvMrRkey(mrHandle);
        return new RdmaMemoryRegion(mrHandle, bufAddr, length, lkey, rkey);
    }

    long mrHandle() {
        return mrHandle;
    }

    long addr() {
        return addr;
    }

    int length() {
        return length;
    }

    int lkey() {
        return lkey;
    }

    int rkey() {
        return rkey;
    }

    void deregister() {
        if (deregistered) {
            return;
        }
        deregistered = true;
        Native.ibvDeregMr(mrHandle);
    }

    @Override
    public String toString() {
        return "RdmaMemoryRegion{" +
                "mrHandle=0x" + Long.toHexString(mrHandle) +
                ", addr=0x" + Long.toHexString(addr) +
                ", length=" + length +
                ", lkey=0x" + Integer.toHexString(lkey) +
                ", rkey=0x" + Integer.toHexString(rkey) +
                '}';
    }
}
