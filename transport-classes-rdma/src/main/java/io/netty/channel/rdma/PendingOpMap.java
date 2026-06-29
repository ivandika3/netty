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
 * Maps wr_id tokens to (registrationId, opcode, userData) for slow-path work
 * request correlation when the userData doesn't fit in 16 bits.
 *
 * Adapted from io_uring's PendingOpMap.
 */
final class PendingOpMap {
    private static final int SLOT_FREE = 0;

    private final long[] tokens;
    private final int[] registrationIds;
    private final byte[] ops;
    private final long[] userDatas;
    private final int[] sequences;
    private int nextSequence;

    PendingOpMap(int initialCapacity) {
        this.tokens = new long[initialCapacity];
        this.registrationIds = new int[initialCapacity];
        this.ops = new byte[initialCapacity];
        this.userDatas = new long[initialCapacity];
        this.sequences = new int[initialCapacity];
    }

    /**
     * Generate the next token. Tokens are negative to distinguish them from
     * fast-path UserData values (which are always positive).
     */
    long nextToken() {
        int seq = nextSequence++;
        return token(seq);
    }

    static long token(int sequence) {
        return -(long) (sequence + 1);
    }

    static int tokenSequence(long token) {
        return (int) (-token - 1);
    }

    void registerNormal(long token, int registrationId, byte op, long userData) {
        int seq = tokenSequence(token);
        int slot = seq % registrationIds.length;
        if (tokens[slot] != SLOT_FREE) {
            // Expand
            throw new IllegalStateException("PendingOpMap full, need to expand");
        }
        tokens[slot] = token;
        registrationIds[slot] = registrationId;
        ops[slot] = op;
        userDatas[slot] = userData;
        sequences[slot] = seq;
    }

    int findSlot(long token) {
        int seq = tokenSequence(token);
        int slot = seq % registrationIds.length;
        if (tokens[slot] == token && sequences[slot] == seq) {
            return slot;
        }
        return -1;
    }

    int registrationId(int slot) {
        return registrationIds[slot];
    }

    byte op(int slot) {
        return ops[slot];
    }

    long userData(int slot) {
        return userDatas[slot];
    }

    void release(int slot) {
        tokens[slot] = SLOT_FREE;
    }
}
