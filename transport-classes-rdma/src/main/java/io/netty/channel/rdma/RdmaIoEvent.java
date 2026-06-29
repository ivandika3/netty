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

import io.netty.channel.IoEvent;

/**
 * {@link IoEvent} that is produced as a result of an {@link RdmaIoOps}.
 *
 * <p>Each instance wraps the fields of an {@code ibv_wc} (work completion).</p>
 */
public final class RdmaIoEvent implements IoEvent {

    private int status;
    private byte opcode;
    private long wrId;
    private int byteLen;
    private int immData;
    private int qpNum;

    RdmaIoEvent() {
    }

    /**
     * Create a new instance.
     *
     * @param status    the WC status.
     * @param opcode    the WC opcode.
     * @param wrId      the work request ID.
     * @param byteLen   the number of bytes transferred.
     * @param immData   immediate data (for RECV_RDMA_WITH_IMM).
     * @param qpNum     the QP number.
     */
    public RdmaIoEvent(int status, byte opcode, long wrId, int byteLen, int immData, int qpNum) {
        this.status = status;
        this.opcode = opcode;
        this.wrId = wrId;
        this.byteLen = byteLen;
        this.immData = immData;
        this.qpNum = qpNum;
    }

    void update(int status, byte opcode, long wrId, int byteLen, int immData, int qpNum) {
        this.status = status;
        this.opcode = opcode;
        this.wrId = wrId;
        this.byteLen = byteLen;
        this.immData = immData;
        this.qpNum = qpNum;
    }

    /**
     * Returns the WC status.
     *
     * @return status.
     */
    public int status() {
        return status;
    }

    /**
     * Returns the WC opcode.
     *
     * @return opcode.
     */
    public byte opcode() {
        return opcode;
    }

    /**
     * Returns the work request ID.
     *
     * @return wrId.
     */
    public long wrId() {
        return wrId;
    }

    /**
     * Returns the number of bytes transferred.
     *
     * @return byteLen.
     */
    public int byteLen() {
        return byteLen;
    }

    /**
     * Returns the immediate data.
     *
     * @return immData.
     */
    public int immData() {
        return immData;
    }

    /**
     * Returns the QP number.
     *
     * @return qpNum.
     */
    public int qpNum() {
        return qpNum;
    }

    @Override
    public String toString() {
        return "RdmaIoEvent{" +
                "status=" + status +
                ", opcode=" + Native.opToStr(opcode) +
                ", wrId=" + wrId +
                ", byteLen=" + byteLen +
                ", immData=0x" + Integer.toHexString(immData) +
                ", qpNum=" + qpNum +
                '}';
    }
}
