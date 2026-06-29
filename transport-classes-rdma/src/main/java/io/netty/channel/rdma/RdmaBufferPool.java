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
import io.netty.util.internal.CleanableDirectBuffer;

import java.nio.ByteBuffer;

/**
 * A pool of pre-registered memory for RDMA send/receive buffers.
 *
 * <p>Allocates one large contiguous block, registers it with the protection
 * domain as a single memory region, and sub-allocates fixed-size chunks.
 * This avoids the overhead of registering/deregistering memory on every I/O.</p>
 */
final class RdmaBufferPool {

    private final RdmaMemoryRegion mr;
    private final CleanableDirectBuffer cleanable;
    private final long baseAddr;
    private final int chunkSize;
    private final int numChunks;
    private final boolean[] used;

    RdmaBufferPool(long pdHandle, int chunkSize, int numChunks, int accessFlags) {
        this.chunkSize = chunkSize;
        this.numChunks = numChunks;
        this.used = new boolean[numChunks];
        int totalSize = chunkSize * numChunks;
        this.cleanable = Buffer.allocateDirectBufferWithNativeOrder(totalSize);
        ByteBuffer buf = cleanable.buffer();
        this.baseAddr = Buffer.memoryAddress(buf);
        this.mr = RdmaMemoryRegion.register(pdHandle, baseAddr, totalSize, accessFlags);
    }

    /**
     * Allocate a chunk from the pool.
     *
     * @return the memory address of the chunk, or 0 if the pool is exhausted.
     */
    long allocate() {
        for (int i = 0; i < numChunks; i++) {
            if (!used[i]) {
                used[i] = true;
                return baseAddr + (long) i * chunkSize;
            }
        }
        return 0;
    }

    /**
     * Free a previously allocated chunk.
     *
     * @param addr the memory address returned by {@link #allocate()}.
     */
    void free(long addr) {
        if (addr < baseAddr || addr >= baseAddr + (long) numChunks * chunkSize) {
            throw new IllegalArgumentException("Address not in pool range");
        }
        int index = (int) ((addr - baseAddr) / chunkSize);
        used[index] = false;
    }

    int lkey() {
        return mr.lkey();
    }

    int rkey() {
        return mr.rkey();
    }

    int chunkSize() {
        return chunkSize;
    }

    void close() {
        mr.deregister();
        cleanable.clean();
    }
}
