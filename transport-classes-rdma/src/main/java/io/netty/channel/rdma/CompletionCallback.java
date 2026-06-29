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
 * Callback invoked for each RDMA work completion.
 */
interface CompletionCallback {

    /**
     * Handle a single work completion.
     *
     * @param status    the WC status (IBV_WC_SUCCESS, IBV_WC_WR_FLUSH_ERR, etc.)
     * @param opcode    the WC opcode (IBV_WC_SEND, IBV_WC_RECV, etc.)
     * @param wrId      the work request ID (correlation token)
     * @param byteLen   the number of bytes transferred
     * @param immData   immediate data (for RECV_RDMA_WITH_IMM)
     * @param qpNum     the QP number
     * @return          {@code true} if this was a "real" I/O completion (not an internal event).
     */
    boolean handle(int status, byte opcode, long wrId, int byteLen, int immData, int qpNum);
}
