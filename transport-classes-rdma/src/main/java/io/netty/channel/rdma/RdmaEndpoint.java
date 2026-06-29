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
 * Wraps the native handles for an RDMA endpoint: a Queue Pair (QP),
 * its associated Completion Queue (CQ), and the Protection Domain (PD)
 * that owns the QP and memory registrations.
 *
 * <p>Instances of this class are created by the {@link RdmaIoHandler} during
 * channel registration and destroyed during channel close.</p>
 */
final class RdmaEndpoint {

    private final long qpHandle;
    private final long cqHandle;
    private final long pdHandle;
    private final long contextHandle;
    private final int qpNum;

    private boolean closed;

    RdmaEndpoint(long qpHandle, long cqHandle, long pdHandle, long contextHandle, int qpNum) {
        this.qpHandle = qpHandle;
        this.cqHandle = cqHandle;
        this.pdHandle = pdHandle;
        this.contextHandle = contextHandle;
        this.qpNum = qpNum;
    }

    long qpHandle() {
        return qpHandle;
    }

    long cqHandle() {
        return cqHandle;
    }

    long pdHandle() {
        return pdHandle;
    }

    long contextHandle() {
        return contextHandle;
    }

    int qpNum() {
        return qpNum;
    }

    /**
     * Transition the QP to the INIT state.
     *
     * @param port        the RDMA device port number.
     * @param accessFlags the QP access flags.
     * @return            0 on success, negative errno on failure.
     */
    int transitionToInit(int port, int accessFlags) {
        int attrMask = Native.IBV_QP_STATE | Native.IBV_QP_PKEY_INDEX |
                Native.IBV_QP_PORT | Native.IBV_QP_ACCESS_FLAGS;
        return Native.ibvModifyQp(qpHandle, Native.IBV_QPS_INIT, attrMask,
                0, 0, port, accessFlags, 0, 0, 0, 0, 0, 0, 0);
    }

    /**
     * Transition the QP to the RTR (Ready to Receive) state.
     *
     * @param destQpn       the destination QP number.
     * @param pathMtu       the path MTU.
     * @param rqPsn         the receive PSN.
     * @param maxDestRdAtomic max outstanding RDMA reads / atomics from remote.
     * @param minRnrTimer   the minimum RNR NAK timer.
     * @return              0 on success, negative errno on failure.
     */
    int transitionToRtr(int destQpn, int pathMtu, int rqPsn,
                        int maxDestRdAtomic, int minRnrTimer) {
        int attrMask = Native.IBV_QP_STATE | Native.IBV_QP_AV |
                Native.IBV_QP_PATH_MTU | Native.IBV_QP_DEST_QPN |
                Native.IBV_QP_RQ_PSN | Native.IBV_QP_MAX_DEST_RD_ATOMIC |
                Native.IBV_QP_MIN_RNR_TIMER;
        return Native.ibvModifyQp(qpHandle, Native.IBV_QPS_RTR, attrMask,
                destQpn, 0, 0, 0, pathMtu, rqPsn, 0,
                maxDestRdAtomic, minRnrTimer, 0, 0);
    }

    /**
     * Transition the QP to the RTS (Ready to Send) state.
     *
     * @param sqPsn         the send PSN.
     * @param maxRdAtomic   max outstanding RDMA reads / atomics to remote.
     * @param timeout       the QP retry timeout.
     * @return              0 on success, negative errno on failure.
     */
    int transitionToRts(int sqPsn, int maxRdAtomic, int timeout) {
        int attrMask = Native.IBV_QP_STATE | Native.IBV_QP_SQ_PSN |
                Native.IBV_QP_MAX_RD_ATOMIC | Native.IBV_QP_TIMEOUT;
        return Native.ibvModifyQp(qpHandle, Native.IBV_QPS_RTS, attrMask,
                0, 0, 0, 0, 0, 0, sqPsn, 0, 0, maxRdAtomic, timeout);
    }

    void close() {
        if (closed) {
            return;
        }
        closed = true;
        Native.ibvDestroyQp(qpHandle);
        Native.ibvDestroyCq(cqHandle);
    }

    @Override
    public String toString() {
        return "RdmaEndpoint{" +
                "qpHandle=0x" + Long.toHexString(qpHandle) +
                ", cqHandle=0x" + Long.toHexString(cqHandle) +
                ", pdHandle=0x" + Long.toHexString(pdHandle) +
                ", qpNum=" + qpNum +
                ", closed=" + closed +
                '}';
    }
}
