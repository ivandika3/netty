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

import io.netty.channel.IoOps;

/**
 * {@link IoOps} implementation for RDMA work requests.
 *
 * <p>Each instance encodes the parameters needed for a single
 * {@code ibv_post_send} or {@code ibv_post_recv} call.</p>
 */
public final class RdmaIoOps implements IoOps {

    private final byte opcode;
    private final long qpHandle;
    private final long wrId;
    private final long sgListAddr;
    private final int numSge;
    private final long remoteAddr;
    private final int rkey;
    private final int sendFlags;
    private final int immData;

    private RdmaIoOps(byte opcode, long qpHandle, long wrId, long sgListAddr, int numSge,
                      long remoteAddr, int rkey, int sendFlags, int immData) {
        this.opcode = opcode;
        this.qpHandle = qpHandle;
        this.wrId = wrId;
        this.sgListAddr = sgListAddr;
        this.numSge = numSge;
        this.remoteAddr = remoteAddr;
        this.rkey = rkey;
        this.sendFlags = sendFlags;
        this.immData = immData;
    }

    byte opcode() {
        return opcode;
    }

    long qpHandle() {
        return qpHandle;
    }

    long wrId() {
        return wrId;
    }

    long sgListAddr() {
        return sgListAddr;
    }

    int numSge() {
        return numSge;
    }

    long remoteAddr() {
        return remoteAddr;
    }

    int rkey() {
        return rkey;
    }

    int sendFlags() {
        return sendFlags;
    }

    int immData() {
        return immData;
    }

    /**
     * Create a new SEND work request.
     *
     * @param qpHandle    the QP handle.
     * @param wrId        the work request ID.
     * @param sgListAddr  the memory address of the SGE array.
     * @param numSge      the number of SGE entries.
     * @param sendFlags   send flags (e.g. {@code IBV_SEND_SIGNALED}).
     * @return            ops.
     */
    static RdmaIoOps newSend(long qpHandle, long wrId, long sgListAddr, int numSge, int sendFlags) {
        return new RdmaIoOps(Native.IBV_WR_SEND, qpHandle, wrId, sgListAddr, numSge,
                0, 0, sendFlags, 0);
    }

    /**
     * Create a new SEND_WITH_IMM work request.
     *
     * @param qpHandle    the QP handle.
     * @param wrId        the work request ID.
     * @param sgListAddr  the memory address of the SGE array.
     * @param numSge      the number of SGE entries.
     * @param sendFlags   send flags.
     * @param immData     the immediate data.
     * @return            ops.
     */
    static RdmaIoOps newSendWithImm(long qpHandle, long wrId, long sgListAddr, int numSge,
                                    int sendFlags, int immData) {
        return new RdmaIoOps(Native.IBV_WR_SEND_WITH_IMM, qpHandle, wrId, sgListAddr, numSge,
                0, 0, sendFlags, immData);
    }

    /**
     * Create a new RDMA_WRITE work request.
     *
     * @param qpHandle    the QP handle.
     * @param wrId        the work request ID.
     * @param sgListAddr  the memory address of the SGE array.
     * @param numSge      the number of SGE entries.
     * @param remoteAddr  the remote virtual address to write to.
     * @param rkey        the remote key.
     * @param sendFlags   send flags.
     * @return            ops.
     */
    static RdmaIoOps newRdmaWrite(long qpHandle, long wrId, long sgListAddr, int numSge,
                                  long remoteAddr, int rkey, int sendFlags) {
        return new RdmaIoOps(Native.IBV_WR_RDMA_WRITE, qpHandle, wrId, sgListAddr, numSge,
                remoteAddr, rkey, sendFlags, 0);
    }

    /**
     * Create a new RDMA_READ work request.
     *
     * @param qpHandle    the QP handle.
     * @param wrId        the work request ID.
     * @param sgListAddr  the memory address of the SGE array.
     * @param numSge      the number of SGE entries.
     * @param remoteAddr  the remote virtual address to read from.
     * @param rkey        the remote key.
     * @param sendFlags   send flags.
     * @return            ops.
     */
    static RdmaIoOps newRdmaRead(long qpHandle, long wrId, long sgListAddr, int numSge,
                                 long remoteAddr, int rkey, int sendFlags) {
        return new RdmaIoOps(Native.IBV_WR_RDMA_READ, qpHandle, wrId, sgListAddr, numSge,
                remoteAddr, rkey, sendFlags, 0);
    }

    /**
     * Create a new RECV work request.
     *
     * @param qpHandle    the QP handle.
     * @param wrId        the work request ID.
     * @param sgListAddr  the memory address of the SGE array.
     * @param numSge      the number of SGE entries.
     * @return            ops.
     */
    static RdmaIoOps newRecv(long qpHandle, long wrId, long sgListAddr, int numSge) {
        return new RdmaIoOps((byte) 0xFF, qpHandle, wrId, sgListAddr, numSge,
                0, 0, 0, 0);
    }

    @Override
    public String toString() {
        return "RdmaIoOps{" +
                "opcode=" + Native.wrOpToStr(opcode) +
                ", qpHandle=" + qpHandle +
                ", wrId=" + wrId +
                ", sgListAddr=0x" + Long.toHexString(sgListAddr) +
                ", numSge=" + numSge +
                ", remoteAddr=0x" + Long.toHexString(remoteAddr) +
                ", rkey=0x" + Integer.toHexString(rkey) +
                ", sendFlags=0x" + Integer.toHexString(sendFlags) +
                ", immData=0x" + Integer.toHexString(immData) +
                '}';
    }
}
