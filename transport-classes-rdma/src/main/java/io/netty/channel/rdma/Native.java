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
import io.netty.channel.unix.Errors;
import io.netty.channel.unix.FileDescriptor;
import io.netty.channel.unix.PeerCredentials;
import io.netty.channel.unix.Unix;
import io.netty.util.internal.ClassInitializerUtil;
import io.netty.util.internal.NativeLibraryLoader;
import io.netty.util.internal.PlatformDependent;
import io.netty.util.internal.SystemPropertyUtil;
import io.netty.util.internal.ThrowableUtil;
import io.netty.util.internal.logging.InternalLogger;
import io.netty.util.internal.logging.InternalLoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.channels.Selector;
import java.nio.file.Path;
import java.util.Locale;

final class Native {
    private static final InternalLogger logger = InternalLoggerFactory.getInstance(Native.class);

    static {
        Selector selector = null;
        try {
            selector = Selector.open();
        } catch (IOException ignore) {
            // ignore
        }

        ClassInitializerUtil.tryLoadClasses(
                Native.class,
                PeerCredentials.class, java.io.FileDescriptor.class
        );

        File tmpDir = PlatformDependent.tmpdir();
        Path tmpFile = tmpDir.toPath().resolve("netty_rdma.tmp");
        try {
            Native.createFile(tmpFile.toString());
        } catch (UnsatisfiedLinkError ignore) {
            loadNativeLibrary();
        } finally {
            tmpFile.toFile().delete();
            try {
                if (selector != null) {
                    selector.close();
                }
            } catch (IOException ignore) {
                // ignore
            }
        }
        Unix.registerInternal(Native::registerUnix);
    }

    // Struct sizes
    static final int SIZEOF_IBV_WC = NativeStaticallyReferencedJniMethods.sizeofIbvWc();
    static final int SIZEOF_IBV_SGE = NativeStaticallyReferencedJniMethods.sizeofIbvSge();
    static final int SIZEOF_IBV_SEND_WR = NativeStaticallyReferencedJniMethods.sizeofIbvSendWr();
    static final int SIZEOF_IBV_RECV_WR = NativeStaticallyReferencedJniMethods.sizeofIbvRecvWr();

    // ibv_wc field offsets
    static final int IBV_WC_OFFSETOF_WR_ID = NativeStaticallyReferencedJniMethods.ibvWcOffsetofWrId();
    static final int IBV_WC_OFFSETOF_STATUS = NativeStaticallyReferencedJniMethods.ibvWcOffsetofStatus();
    static final int IBV_WC_OFFSETOF_OPCODE = NativeStaticallyReferencedJniMethods.ibvWcOffsetofOpcode();
    static final int IBV_WC_OFFSETOF_BYTE_LEN = NativeStaticallyReferencedJniMethods.ibvWcOffsetofByteLen();
    static final int IBV_WC_OFFSETOF_IMM_DATA = NativeStaticallyReferencedJniMethods.ibvWcOffsetofImmData();
    static final int IBV_WC_OFFSETOF_QP_NUM = NativeStaticallyReferencedJniMethods.ibvWcOffsetofQpNum();

    // ibv_sge field offsets
    static final int IBV_SGE_OFFSETOF_ADDR = NativeStaticallyReferencedJniMethods.ibvSgeOffsetofAddr();
    static final int IBV_SGE_OFFSETOF_LENGTH = NativeStaticallyReferencedJniMethods.ibvSgeOffsetofLength();
    static final int IBV_SGE_OFFSETOF_LKEY = NativeStaticallyReferencedJniMethods.ibvSgeOffsetofLkey();

    // Verbs send opcodes
    static final byte IBV_WR_SEND = (byte) NativeStaticallyReferencedJniMethods.ibvWrSend();
    static final byte IBV_WR_RDMA_WRITE = (byte) NativeStaticallyReferencedJniMethods.ibvWrRdmaWrite();
    static final byte IBV_WR_RDMA_READ = (byte) NativeStaticallyReferencedJniMethods.ibvWrRdmaRead();
    static final byte IBV_WR_SEND_WITH_IMM = (byte) NativeStaticallyReferencedJniMethods.ibvWrSendWithImm();

    // Verbs WC opcodes
    static final byte IBV_WC_SEND = (byte) NativeStaticallyReferencedJniMethods.ibvWcSend();
    static final byte IBV_WC_RDMA_WRITE = (byte) NativeStaticallyReferencedJniMethods.ibvWcRdmaWrite();
    static final byte IBV_WC_RDMA_READ = (byte) NativeStaticallyReferencedJniMethods.ibvWcRdmaRead();
    static final byte IBV_WC_RECV = (byte) NativeStaticallyReferencedJniMethods.ibvWcRecv();
    static final byte IBV_WC_RECV_RDMA_WITH_IMM = (byte) NativeStaticallyReferencedJniMethods.ibvWcRecvRdmaWithImm();

    // Verbs WC status
    static final int IBV_WC_SUCCESS = NativeStaticallyReferencedJniMethods.ibvWcSuccess();
    static final int IBV_WC_WR_FLUSH_ERR = NativeStaticallyReferencedJniMethods.ibvWcWrFlushErr();
    static final int IBV_WC_RNR_RETRY_ERR = NativeStaticallyReferencedJniMethods.ibvWcRnrRetryErr();
    static final int IBV_WC_RETRY_ERR = NativeStaticallyReferencedJniMethods.ibvWcRetryErr();
    static final int IBV_WC_LOC_ACCESS_ERR = NativeStaticallyReferencedJniMethods.ibvWcLocAccessErr();
    static final int IBV_WC_REM_ACCESS_ERR = NativeStaticallyReferencedJniMethods.ibvWcRemAccessErr();
    static final int IBV_WC_LOC_QP_OP_ERR = NativeStaticallyReferencedJniMethods.ibvWcLocQpOpErr();
    static final int IBV_WC_REM_OP_ERR = NativeStaticallyReferencedJniMethods.ibvWcRemOpErr();

    // Send flags
    static final int IBV_SEND_SIGNALED = NativeStaticallyReferencedJniMethods.ibvSendSignaled();
    static final int IBV_SEND_INLINE = NativeStaticallyReferencedJniMethods.ibvSendInline();
    static final int IBV_SEND_FENCE = NativeStaticallyReferencedJniMethods.ibvSendFence();

    // MR access flags
    static final int IBV_ACCESS_LOCAL_WRITE = NativeStaticallyReferencedJniMethods.ibvAccessLocalWrite();
    static final int IBV_ACCESS_REMOTE_WRITE = NativeStaticallyReferencedJniMethods.ibvAccessRemoteWrite();
    static final int IBV_ACCESS_REMOTE_READ = NativeStaticallyReferencedJniMethods.ibvAccessRemoteRead();
    static final int IBV_ACCESS_REMOTE_ATOMIC = NativeStaticallyReferencedJniMethods.ibvAccessRemoteAtomic();
    static final int IBV_ACCESS_MW_BIND = NativeStaticallyReferencedJniMethods.ibvAccessMwBind();

    // QP states
    static final int IBV_QPS_RESET = NativeStaticallyReferencedJniMethods.ibvQpStateReset();
    static final int IBV_QPS_INIT = NativeStaticallyReferencedJniMethods.ibvQpStateInit();
    static final int IBV_QPS_RTR = NativeStaticallyReferencedJniMethods.ibvQpStateRtr();
    static final int IBV_QPS_RTS = NativeStaticallyReferencedJniMethods.ibvQpStateRts();
    static final int IBV_QPS_SQD = NativeStaticallyReferencedJniMethods.ibvQpStateSqd();
    static final int IBV_QPS_SQER = NativeStaticallyReferencedJniMethods.ibvQpStateSqdr();
    static final int IBV_QPS_ERR = NativeStaticallyReferencedJniMethods.ibvQpStateError();

    // QP type
    static final int IBV_QPT_RC = NativeStaticallyReferencedJniMethods.ibvQpTypeRc();

    // QP attribute masks
    static final int IBV_QP_STATE = NativeStaticallyReferencedJniMethods.ibvQpAttrState();
    static final int IBV_QP_PKEY_INDEX = NativeStaticallyReferencedJniMethods.ibvQpAttrPkeyIndex();
    static final int IBV_QP_PORT = NativeStaticallyReferencedJniMethods.ibvQpAttrPort();
    static final int IBV_QP_ACCESS_FLAGS = NativeStaticallyReferencedJniMethods.ibvQpAttrAccessFlags();
    static final int IBV_QP_AV = NativeStaticallyReferencedJniMethods.ibvQpAttrAhAttr();
    static final int IBV_QP_PATH_MTU = NativeStaticallyReferencedJniMethods.ibvQpAttrPathMtu();
    static final int IBV_QP_DEST_QPN = NativeStaticallyReferencedJniMethods.ibvQpAttrDestQpn();
    static final int IBV_QP_RQ_PSN = NativeStaticallyReferencedJniMethods.ibvQpAttrRqPsn();
    static final int IBV_QP_SQ_PSN = NativeStaticallyReferencedJniMethods.ibvQpAttrSqPsn();
    static final int IBV_QP_MAX_DEST_RD_ATOMIC = NativeStaticallyReferencedJniMethods.ibvQpAttrMaxDestRdAtomic();
    static final int IBV_QP_MIN_RNR_TIMER = NativeStaticallyReferencedJniMethods.ibvQpAttrMinRnrTimer();
    static final int IBV_QP_MAX_RD_ATOMIC = NativeStaticallyReferencedJniMethods.ibvQpAttrMaxRdAtomic();
    static final int IBV_QP_TIMEOUT = NativeStaticallyReferencedJniMethods.ibvQpAttrTimeout();

    // CM event types
    static final int RDMA_CM_EVENT_ADDR_RESOLVED = NativeStaticallyReferencedJniMethods.rdmaCmEventAddrResolved();
    static final int RDMA_CM_EVENT_ADDR_ERROR = NativeStaticallyReferencedJniMethods.rdmaCmEventAddrError();
    static final int RDMA_CM_EVENT_ROUTE_RESOLVED = NativeStaticallyReferencedJniMethods.rdmaCmEventRouteResolved();
    static final int RDMA_CM_EVENT_ROUTE_ERROR = NativeStaticallyReferencedJniMethods.rdmaCmEventRouteError();
    static final int RDMA_CM_EVENT_CONNECT_REQUEST = NativeStaticallyReferencedJniMethods.rdmaCmEventConnectRequest();
    static final int RDMA_CM_EVENT_CONNECT_RESPONSE = NativeStaticallyReferencedJniMethods.rdmaCmEventConnectResponse();
    static final int RDMA_CM_EVENT_CONNECT_ERROR = NativeStaticallyReferencedJniMethods.rdmaCmEventConnectError();
    static final int RDMA_CM_EVENT_UNREACHABLE = NativeStaticallyReferencedJniMethods.rdmaCmEventUnreachable();
    static final int RDMA_CM_EVENT_REJECTED = NativeStaticallyReferencedJniMethods.rdmaCmEventRejected();
    static final int RDMA_CM_EVENT_ESTABLISHED = NativeStaticallyReferencedJniMethods.rdmaCmEventEstablished();
    static final int RDMA_CM_EVENT_DISCONNECTED = NativeStaticallyReferencedJniMethods.rdmaCmEventDisconnected();
    static final int RDMA_CM_EVENT_DEVICE_REMOVAL = NativeStaticallyReferencedJniMethods.rdmaCmEventDeviceRemoval();
    static final int RDMA_CM_EVENT_MULTICAST_JOIN = NativeStaticallyReferencedJniMethods.rdmaCmEventMulticastJoin();
    static final int RDMA_CM_EVENT_MULTICAST_ERROR = NativeStaticallyReferencedJniMethods.rdmaCmEventMulticastError();
    static final int RDMA_CM_EVENT_ADDR_CHANGE = NativeStaticallyReferencedJniMethods.rdmaCmEventAddrChange();
    static final int RDMA_CM_EVENT_TIMEWAIT_EXIT = NativeStaticallyReferencedJniMethods.rdmaCmEventTimeWaitExit();

    // Misc
    static final int PAGE_SIZE = NativeStaticallyReferencedJniMethods.pageSize();
    static final int SIZEOF_SOCKADDR_IN = NativeStaticallyReferencedJniMethods.sizeofSockaddrIn();
    static final int SIZEOF_SOCKADDR_IN6 = NativeStaticallyReferencedJniMethods.sizeofSockaddrIn6();
    static final int SIZEOF_SOCKADDR_STORAGE = NativeStaticallyReferencedJniMethods.sizeofSockaddrStorage();

    static String opToStr(byte op) {
        if (op == IBV_WC_SEND) {
            return "SEND";
        }
        if (op == IBV_WC_RDMA_WRITE) {
            return "RDMA_WRITE";
        }
        if (op == IBV_WC_RDMA_READ) {
            return "RDMA_READ";
        }
        if (op == IBV_WC_RECV) {
            return "RECV";
        }
        if (op == IBV_WC_RECV_RDMA_WITH_IMM) {
            return "RECV_RDMA_WITH_IMM";
        }
        return "[WC_OPCODE " + op + ']';
    }

    static String wrOpToStr(byte op) {
        if (op == IBV_WR_SEND) {
            return "SEND";
        }
        if (op == IBV_WR_RDMA_WRITE) {
            return "RDMA_WRITE";
        }
        if (op == IBV_WR_RDMA_READ) {
            return "RDMA_READ";
        }
        if (op == IBV_WR_SEND_WITH_IMM) {
            return "SEND_WITH_IMM";
        }
        return "[WR_OPCODE " + op + ']';
    }

    static String cmEventToStr(int eventType) {
        if (eventType == RDMA_CM_EVENT_ADDR_RESOLVED) {
            return "ADDR_RESOLVED";
        }
        if (eventType == RDMA_CM_EVENT_ADDR_ERROR) {
            return "ADDR_ERROR";
        }
        if (eventType == RDMA_CM_EVENT_ROUTE_RESOLVED) {
            return "ROUTE_RESOLVED";
        }
        if (eventType == RDMA_CM_EVENT_ROUTE_ERROR) {
            return "ROUTE_ERROR";
        }
        if (eventType == RDMA_CM_EVENT_CONNECT_REQUEST) {
            return "CONNECT_REQUEST";
        }
        if (eventType == RDMA_CM_EVENT_CONNECT_RESPONSE) {
            return "CONNECT_RESPONSE";
        }
        if (eventType == RDMA_CM_EVENT_CONNECT_ERROR) {
            return "CONNECT_ERROR";
        }
        if (eventType == RDMA_CM_EVENT_UNREACHABLE) {
            return "UNREACHABLE";
        }
        if (eventType == RDMA_CM_EVENT_REJECTED) {
            return "REJECTED";
        }
        if (eventType == RDMA_CM_EVENT_ESTABLISHED) {
            return "ESTABLISHED";
        }
        if (eventType == RDMA_CM_EVENT_DISCONNECTED) {
            return "DISCONNECTED";
        }
        if (eventType == RDMA_CM_EVENT_DEVICE_REMOVAL) {
            return "DEVICE_REMOVAL";
        }
        if (eventType == RDMA_CM_EVENT_MULTICAST_JOIN) {
            return "MULTICAST_JOIN";
        }
        if (eventType == RDMA_CM_EVENT_MULTICAST_ERROR) {
            return "MULTICAST_ERROR";
        }
        if (eventType == RDMA_CM_EVENT_ADDR_CHANGE) {
            return "ADDR_CHANGE";
        }
        if (eventType == RDMA_CM_EVENT_TIMEWAIT_EXIT) {
            return "TIMEWAIT_EXIT";
        }
        return "[CM_EVENT " + eventType + ']';
    }

    // ---- JNI native methods ----

    // Verbs: device + context
    static native String[] ibvGetDeviceList();
    static native long ibvOpenDevice(String deviceName);
    static native void ibvCloseDevice(long contextHandle);
    static native int[] ibvQueryDevice(long contextHandle);

    // Verbs: Protection Domain
    static native long ibvAllocPd(long contextHandle);
    static native int ibvDeallocPd(long pdHandle);

    // Verbs: Completion Queue
    static native long ibvCreateCq(long contextHandle, int cqeSize, long compChannelHandle, int compVector);
    static native int ibvDestroyCq(long cqHandle);
    static native int ibvPollCq(long cqHandle, long wcArrayAddress, int maxWc);
    static native int ibvReqNotifyCq(long cqHandle, int solicitedOnly);
    static native long ibvGetCqEvent(long compChannelHandle);
    static native void ibvAckCqEvents(long cqHandle, int numEvents);

    // Verbs: Completion Channel
    static native long ibvCreateCompChannel(long contextHandle);
    static native int ibvDestroyCompChannel(long compChannelHandle);
    static native int ibvGetCompChannelFd(long compChannelHandle);

    // Verbs: Queue Pair
    static native long ibvCreateQp(long pdHandle, int qpType, int maxSendWr, int maxRecvWr,
                                   int maxSendSge, int maxRecvSge, int maxInlineData,
                                   long sendCqHandle, long recvCqHandle);
    static native int ibvDestroyQp(long qpHandle);
    static native int ibvModifyQp(long qpHandle, int newState, int attrMask,
                                  int destQpn, int qkey, int port, int accessFlags,
                                  int pathMtu, int rqPsn, int sqPsn,
                                  int maxDestRdAtomic, int minRnrTimer,
                                  int maxRdAtomic, int timeout);
    static native int ibvQueryQpState(long qpHandle);

    // Verbs: Memory Registration
    static native long ibvRegMr(long pdHandle, long bufAddr, int length, int accessFlags);
    static native int ibvDeregMr(long mrHandle);
    static native int ibvMrLkey(long mrHandle);
    static native int ibvMrRkey(long mrHandle);

    // Verbs: Work Request Posting
    static native int ibvPostSend(long qpHandle, byte opcode, long wrId, long sgListAddr,
                                  int numSge, long remoteAddr, int rkey, int sendFlags,
                                  int immData);
    static native int ibvPostRecv(long qpHandle, long wrId, long sgListAddr, int numSge);

    // CM: Event Channel
    static native long rdmaCreateEventChannel();
    static native void rdmaDestroyEventChannel(long channelHandle);
    static native int rdmaGetEventChannelFd(long channelHandle);

    // CM: ID and Events
    static native long rdmaCreateId(long eventChannelHandle);
    static native int rdmaDestroyId(long cmIdHandle);
    static native int[] rdmaGetCmEvent(long eventChannelHandle);
    static native int rdmaAckCmEvent(long eventHandle);
    static native long rdmaGetCmEventId(int[] eventData);

    // CM: Address + Route
    static native int rdmaResolveAddr(long cmIdHandle, byte[] srcAddr, byte[] dstAddr, int timeoutMs);
    static native int rdmaResolveRoute(long cmIdHandle, int timeoutMs);

    // CM: Bind + Listen
    static native int rdmaBindAddr(long cmIdHandle, byte[] addr);
    static native int rdmaListen(long cmIdHandle, int backlog);

    // CM: Connect + Accept + Reject
    static native int rdmaConnect(long cmIdHandle, int qpNum, int qkey);
    static native int rdmaAccept(long cmIdHandle, int qpNum, int qkey);
    static native int rdmaReject(long cmIdHandle, byte[] reason);

    // CM: Disconnect
    static native int rdmaDisconnect(long cmIdHandle);

    // CM: Create QP on CM ID
    static native long rdmaCreateQp(long cmIdHandle, long pdHandle, long sendCqHandle, long recvCqHandle,
                                    int maxSendWr, int maxRecvWr, int maxSendSge, int maxRecvSge,
                                    int maxInlineData);

    // EventFd for wakeup
    static native int blockingEventFd();
    static native void eventFdWrite(int fd, long value);

    static FileDescriptor newBlockingEventFd() {
        return new FileDescriptor(blockingEventFd());
    }

    // Utility
    static native int createFile(String name);
    static native int registerUnix();

    private Native() {
    }

    private static void loadNativeLibrary() {
        String name = PlatformDependent.normalizedOs().toLowerCase(Locale.ROOT).trim();
        if (!name.startsWith("linux")) {
            throw new IllegalStateException("RDMA transport is only supported on Linux");
        }
        String staticLibName = "netty_transport_native_rdma";
        String sharedLibName = staticLibName + '_' + PlatformDependent.normalizedArch();
        ClassLoader cl = PlatformDependent.getClassLoader(Native.class);
        try {
            NativeLibraryLoader.load(sharedLibName, cl);
        } catch (UnsatisfiedLinkError e1) {
            try {
                NativeLibraryLoader.load(staticLibName, cl);
                logger.info("Failed to load RDMA native library");
            } catch (UnsatisfiedLinkError e2) {
                ThrowableUtil.addSuppressed(e1, e2);
                throw e1;
            }
        }
    }
}
