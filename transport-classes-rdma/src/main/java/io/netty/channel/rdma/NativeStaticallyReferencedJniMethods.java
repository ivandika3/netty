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
 * This class is necessary to break the cyclic dependency that would otherwise
 * be created by the static initializer of {@link Native}. All JNI methods
 * declared here are called during the static initialization of {@link Native}
 * to populate compile-time constant values.
 */
final class NativeStaticallyReferencedJniMethods {

    private NativeStaticallyReferencedJniMethods() {
    }

    // Struct sizes
    static native int sizeofIbvWc();
    static native int sizeofIbvSge();
    static native int sizeofIbvSendWr();
    static native int sizeofIbvRecvWr();

    // ibv_wc field offsets
    static native int ibvWcOffsetofWrId();
    static native int ibvWcOffsetofStatus();
    static native int ibvWcOffsetofOpcode();
    static native int ibvWcOffsetofByteLen();
    static native int ibvWcOffsetofImmData();
    static native int ibvWcOffsetofQpNum();

    // ibv_sge field offsets
    static native int ibvSgeOffsetofAddr();
    static native int ibvSgeOffsetofLength();
    static native int ibvSgeOffsetofLkey();

    // ibv_send_wr field offsets
    static native int ibvSendWrOffsetofWrId();
    static native int ibvSendWrOffsetofNext();
    static native int ibvSendWrOffsetofSgList();
    static native int ibvSendWrOffsetofNumSge();
    static native int ibvSendWrOffsetofOpcode();
    static native int ibvSendWrOffsetofSendFlags();
    static native int ibvSendWrOffsetofWrRdmaRemoteAddr();
    static native int ibvSendWrOffsetofWrRdmaRkey();
    static native int ibvSendWrOffsetofImmData();

    // ibv_recv_wr field offsets
    static native int ibvRecvWrOffsetofWrId();
    static native int ibvRecvWrOffsetofNext();
    static native int ibvRecvWrOffsetofSgList();
    static native int ibvRecvWrOffsetofNumSge();

    // Verbs send opcodes (ibv_wr_opcode)
    static native int ibvWrSend();
    static native int ibvWrRdmaWrite();
    static native int ibvWrRdmaRead();
    static native int ibvWrSendWithImm();

    // Verbs WC opcodes (ibv_wc_opcode)
    static native int ibvWcSend();
    static native int ibvWcRdmaWrite();
    static native int ibvWcRdmaRead();
    static native int ibvWcRecv();
    static native int ibvWcRecvRdmaWithImm();

    // Verbs WC status
    static native int ibvWcSuccess();
    static native int ibvWcWrFlushErr();
    static native int ibvWcRnrRetryErr();
    static native int ibvWcRetryErr();
    static native int ibvWcLocAccessErr();
    static native int ibvWcRemAccessErr();
    static native int ibvWcLocQpOpErr();
    static native int ibvWcRemOpErr();

    // Send flags
    static native int ibvSendSignaled();
    static native int ibvSendInline();
    static native int ibvSendFence();

    // MR access flags
    static native int ibvAccessLocalWrite();
    static native int ibvAccessRemoteWrite();
    static native int ibvAccessRemoteRead();
    static native int ibvAccessRemoteAtomic();
    static native int ibvAccessMwBind();

    // QP states
    static native int ibvQpStateReset();
    static native int ibvQpStateInit();
    static native int ibvQpStateRtr();
    static native int ibvQpStateRts();
    static native int ibvQpStateError();
    static native int ibvQpStateSqdr();
    static native int ibvQpStateSqd();

    // QP type
    static native int ibvQpTypeRc();

    // QP attribute masks
    static native int ibvQpAttrState();
    static native int ibvQpAttrPkeyIndex();
    static native int ibvQpAttrPort();
    static native int ibvQpAttrAccessFlags();
    static native int ibvQpAttrDestQpn();
    static native int ibvQpAttrAhAttr();
    static native int ibvQpAttrPathMtu();
    static native int ibvQpAttrRqPsn();
    static native int ibvQpAttrSqPsn();
    static native int ibvQpAttrMaxDestRdAtomic();
    static native int ibvQpAttrMinRnrTimer();
    static native int ibvQpAttrMaxRdAtomic();
    static native int ibvQpAttrTimeout();

    // CM event types
    static native int rdmaCmEventAddrResolved();
    static native int rdmaCmEventAddrError();
    static native int rdmaCmEventRouteResolved();
    static native int rdmaCmEventRouteError();
    static native int rdmaCmEventConnectRequest();
    static native int rdmaCmEventConnectResponse();
    static native int rdmaCmEventConnectError();
    static native int rdmaCmEventUnreachable();
    static native int rdmaCmEventRejected();
    static native int rdmaCmEventEstablished();
    static native int rdmaCmEventDisconnected();
    static native int rdmaCmEventDeviceRemoval();
    static native int rdmaCmEventMulticastJoin();
    static native int rdmaCmEventMulticastError();
    static native int rdmaCmEventAddrChange();
    static native int rdmaCmEventTimeWaitExit();

    // Misc
    static native int pageSize();
    static native int sizeofSockaddrIn();
    static native int sizeofSockaddrIn6();
    static native int sizeofSockaddrStorage();
}
