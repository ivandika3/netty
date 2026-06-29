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
#include "netty_rdma.h"
#include <dlfcn.h>

// RDMA headers - these will be available on systems with rdma-core installed.
#include <infiniband/verbs.h>
#include <rdma/rdma_cma.h>

// JNI utility functions from netty-jni-util
#include "netty_jni_util.h"

static char* staticPackagePrefix = NULL;
static int register_unix_called = 0;

// We store ibv_context* as jlong handles. Similarly for PD, CQ, QP, MR.
// The handle is just the pointer cast to jlong.

static jlong pointer_to_jlong(void* ptr) {
    return (jlong)(intptr_t)ptr;
}

static void* jlong_to_pointer(jlong handle) {
    return (void*)(intptr_t)handle;
}

// ---- Statically referenced JNI methods (compile-time constants) ----

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_sizeofIbvWc
  (JNIEnv* env, jclass clazz) {
    return (jint) sizeof(struct ibv_wc);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_sizeofIbvSge
  (JNIEnv* env, jclass clazz) {
    return (jint) sizeof(struct ibv_sge);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_sizeofIbvSendWr
  (JNIEnv* env, jclass clazz) {
    return (jint) sizeof(struct ibv_send_wr);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_sizeofIbvRecvWr
  (JNIEnv* env, jclass clazz) {
    return (jint) sizeof(struct ibv_recv_wr);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcOffsetofWrId
  (JNIEnv* env, jclass clazz) {
    return (jint) offsetof(struct ibv_wc, wr_id);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcOffsetofStatus
  (JNIEnv* env, jclass clazz) {
    return (jint) offsetof(struct ibv_wc, status);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcOffsetofOpcode
  (JNIEnv* env, jclass clazz) {
    return (jint) offsetof(struct ibv_wc, opcode);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcOffsetofByteLen
  (JNIEnv* env, jclass clazz) {
    return (jint) offsetof(struct ibv_wc, byte_len);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcOffsetofImmData
  (JNIEnv* env, jclass clazz) {
    return (jint) offsetof(struct ibv_wc, imm_data);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcOffsetofQpNum
  (JNIEnv* env, jclass clazz) {
    return (jint) offsetof(struct ibv_wc, qp_num);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvSgeOffsetofAddr
  (JNIEnv* env, jclass clazz) {
    return (jint) offsetof(struct ibv_sge, addr);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvSgeOffsetofLength
  (JNIEnv* env, jclass clazz) {
    return (jint) offsetof(struct ibv_sge, length);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvSgeOffsetofLkey
  (JNIEnv* env, jclass clazz) {
    return (jint) offsetof(struct ibv_sge, lkey);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvSendWrOffsetofWrId
  (JNIEnv* env, jclass clazz) {
    return (jint) offsetof(struct ibv_send_wr, wr_id);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvSendWrOffsetofNext
  (JNIEnv* env, jclass clazz) {
    return (jint) offsetof(struct ibv_send_wr, next);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvSendWrOffsetofSgList
  (JNIEnv* env, jclass clazz) {
    return (jint) offsetof(struct ibv_send_wr, sg_list);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvSendWrOffsetofNumSge
  (JNIEnv* env, jclass clazz) {
    return (jint) offsetof(struct ibv_send_wr, num_sge);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvSendWrOffsetofOpcode
  (JNIEnv* env, jclass clazz) {
    return (jint) offsetof(struct ibv_send_wr, opcode);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvSendWrOffsetofSendFlags
  (JNIEnv* env, jclass clazz) {
    return (jint) offsetof(struct ibv_send_wr, send_flags);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvSendWrOffsetofWrRdmaRemoteAddr
  (JNIEnv* env, jclass clazz) {
    return (jint) offsetof(struct ibv_send_wr, wr.rdma.remote_addr);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvSendWrOffsetofWrRdmaRkey
  (JNIEnv* env, jclass clazz) {
    return (jint) offsetof(struct ibv_send_wr, wr.rdma.rkey);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvSendWrOffsetofImmData
  (JNIEnv* env, jclass clazz) {
    return (jint) offsetof(struct ibv_send_wr, imm_data);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvRecvWrOffsetofWrId
  (JNIEnv* env, jclass clazz) {
    return (jint) offsetof(struct ibv_recv_wr, wr_id);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvRecvWrOffsetofNext
  (JNIEnv* env, jclass clazz) {
    return (jint) offsetof(struct ibv_recv_wr, next);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvRecvWrOffsetofSgList
  (JNIEnv* env, jclass clazz) {
    return (jint) offsetof(struct ibv_recv_wr, sg_list);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvRecvWrOffsetofNumSge
  (JNIEnv* env, jclass clazz) {
    return (jint) offsetof(struct ibv_recv_wr, num_sge);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWrSend
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_WR_SEND;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWrRdmaWrite
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_WR_RDMA_WRITE;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWrRdmaRead
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_WR_RDMA_READ;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWrSendWithImm
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_WR_SEND_WITH_IMM;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcSend
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_WC_SEND;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcRdmaWrite
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_WC_RDMA_WRITE;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcRdmaRead
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_WC_RDMA_READ;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcRecv
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_WC_RECV;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcRecvRdmaWithImm
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_WC_RECV_RDMA_WITH_IMM;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcSuccess
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_WC_SUCCESS;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcWrFlushErr
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_WC_WR_FLUSH_ERR;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcRnrRetryErr
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_WC_RNR_RETRY_EXC_ERR;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcRetryErr
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_WC_RETRY_EXC_ERR;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcLocAccessErr
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_WC_LOC_ACCESS_ERR;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcRemAccessErr
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_WC_REM_ACCESS_ERR;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcLocQpOpErr
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_WC_LOC_QP_OP_ERR;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcRemOpErr
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_WC_REM_OP_ERR;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvSendSignaled
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_SEND_SIGNALED;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvSendInline
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_SEND_INLINE;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvSendFence
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_SEND_FENCE;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvAccessLocalWrite
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_ACCESS_LOCAL_WRITE;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvAccessRemoteWrite
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_ACCESS_REMOTE_WRITE;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvAccessRemoteRead
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_ACCESS_REMOTE_READ;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvAccessRemoteAtomic
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_ACCESS_REMOTE_ATOMIC;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvAccessMwBind
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_ACCESS_MW_BIND;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpStateReset
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_QPS_RESET;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpStateInit
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_QPS_INIT;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpStateRtr
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_QPS_RTR;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpStateRts
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_QPS_RTS;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpStateSqd
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_QPS_SQD;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpStateSqdr
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_QPS_SQD;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpStateError
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_QPS_ERR;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpTypeRc
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_QPT_RC;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpTypeUd
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_QPT_UD;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrState
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_QP_STATE;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrPkeyIndex
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_QP_PKEY_INDEX;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrPort
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_QP_PORT;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrAccessFlags
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_QP_ACCESS_FLAGS;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrQkey
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_QP_QKEY;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrDestQpn
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_QP_DEST_QPN;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrAhAttr
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_QP_AV;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrPathMtu
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_QP_PATH_MTU;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrRqPsn
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_QP_RQ_PSN;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrSqPsn
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_QP_SQ_PSN;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrMaxDestRdAtomic
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_QP_MAX_DEST_RD_ATOMIC;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrMinRnrTimer
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_QP_MIN_RNR_TIMER;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrMaxRdAtomic
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_QP_MAX_QP_RD_ATOMIC;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrTimeout
  (JNIEnv* env, jclass clazz) {
    return (jint) IBV_QP_TIMEOUT;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventAddrResolved
  (JNIEnv* env, jclass clazz) {
    return (jint) RDMA_CM_EVENT_ADDR_RESOLVED;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventAddrError
  (JNIEnv* env, jclass clazz) {
    return (jint) RDMA_CM_EVENT_ADDR_ERROR;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventRouteResolved
  (JNIEnv* env, jclass clazz) {
    return (jint) RDMA_CM_EVENT_ROUTE_RESOLVED;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventRouteError
  (JNIEnv* env, jclass clazz) {
    return (jint) RDMA_CM_EVENT_ROUTE_ERROR;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventConnectRequest
  (JNIEnv* env, jclass clazz) {
    return (jint) RDMA_CM_EVENT_CONNECT_REQUEST;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventConnectResponse
  (JNIEnv* env, jclass clazz) {
    return (jint) RDMA_CM_EVENT_CONNECT_RESPONSE;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventConnectError
  (JNIEnv* env, jclass clazz) {
    return (jint) RDMA_CM_EVENT_CONNECT_ERROR;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventUnreachable
  (JNIEnv* env, jclass clazz) {
    return (jint) RDMA_CM_EVENT_UNREACHABLE;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventRejected
  (JNIEnv* env, jclass clazz) {
    return (jint) RDMA_CM_EVENT_REJECTED;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventEstablished
  (JNIEnv* env, jclass clazz) {
    return (jint) RDMA_CM_EVENT_ESTABLISHED;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventDisconnected
  (JNIEnv* env, jclass clazz) {
    return (jint) RDMA_CM_EVENT_DISCONNECTED;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventDeviceRemoval
  (JNIEnv* env, jclass clazz) {
    return (jint) RDMA_CM_EVENT_DEVICE_REMOVAL;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventMulticastJoin
  (JNIEnv* env, jclass clazz) {
    return (jint) RDMA_CM_EVENT_MULTICAST_JOIN;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventMulticastError
  (JNIEnv* env, jclass clazz) {
    return (jint) RDMA_CM_EVENT_MULTICAST_ERROR;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventAddrChange
  (JNIEnv* env, jclass clazz) {
    return (jint) RDMA_CM_EVENT_ADDR_CHANGE;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventTimeWaitExit
  (JNIEnv* env, jclass clazz) {
    return (jint) RDMA_CM_EVENT_TIMEWAIT_EXIT;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_pageSize
  (JNIEnv* env, jclass clazz) {
    return (jint) sysconf(_SC_PAGESIZE);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_sizeofSockaddrIn
  (JNIEnv* env, jclass clazz) {
    return (jint) sizeof(struct sockaddr_in);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_sizeofSockaddrIn6
  (JNIEnv* env, jclass clazz) {
    return (jint) sizeof(struct sockaddr_in6);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_sizeofSockaddrStorage
  (JNIEnv* env, jclass clazz) {
    return (jint) sizeof(struct sockaddr_storage);
}

// ---- Native JNI methods ----

JNIEXPORT jobjectArray JNICALL Java_io_netty_channel_rdma_Native_ibvGetDeviceList
  (JNIEnv* env, jclass clazz) {
    int num_devices = 0;
    struct ibv_device** dev_list = ibv_get_device_list(&num_devices);
    if (dev_list == NULL || num_devices == 0) {
        if (dev_list != NULL) {
            ibv_free_device_list(dev_list);
        }
        return NULL;
    }

    jclass strClass = (*env)->FindClass(env, "java/lang/String");
    jobjectArray result = (*env)->NewObjectArray(env, num_devices, strClass, NULL);
    for (int i = 0; i < num_devices; i++) {
        const char* name = ibv_get_device_name(dev_list[i]);
        if (name != NULL) {
            jstring jname = (*env)->NewStringUTF(env, name);
            (*env)->SetObjectArrayElement(env, result, i, jname);
            (*env)->DeleteLocalRef(env, jname);
        }
    }
    ibv_free_device_list(dev_list);
    return result;
}

JNIEXPORT jlong JNICALL Java_io_netty_channel_rdma_Native_ibvOpenDevice
  (JNIEnv* env, jclass clazz, jstring deviceName) {
    const char* name = (*env)->GetStringUTFChars(env, deviceName, NULL);
    if (name == NULL) {
        return 0;
    }
    int num_devices = 0;
    struct ibv_device** dev_list = ibv_get_device_list(&num_devices);
    struct ibv_context* ctx = NULL;
    for (int i = 0; i < num_devices; i++) {
        const char* dev_name = ibv_get_device_name(dev_list[i]);
        if (dev_name != NULL && strcmp(dev_name, name) == 0) {
            ctx = ibv_open_device(dev_list[i]);
            break;
        }
    }
    ibv_free_device_list(dev_list);
    (*env)->ReleaseStringUTFChars(env, deviceName, name);
    return pointer_to_jlong(ctx);
}

JNIEXPORT void JNICALL Java_io_netty_channel_rdma_Native_ibvCloseDevice
  (JNIEnv* env, jclass clazz, jlong contextHandle) {
    struct ibv_context* ctx = (struct ibv_context*) jlong_to_pointer(contextHandle);
    if (ctx != NULL) {
        ibv_close_device(ctx);
    }
}

JNIEXPORT jintArray JNICALL Java_io_netty_channel_rdma_Native_ibvQueryDevice
  (JNIEnv* env, jclass clazz, jlong contextHandle) {
    struct ibv_context* ctx = (struct ibv_context*) jlong_to_pointer(contextHandle);
    if (ctx == NULL) {
        return NULL;
    }
    struct ibv_device_attr attr;
    if (ibv_query_device(ctx, &attr) != 0) {
        return NULL;
    }
    jintArray result = (*env)->NewIntArray(env, 3);
    if (result == NULL) {
        return NULL;
    }
    jint vals[3];
    vals[0] = (jint) attr.device_cap_flags;
    vals[1] = (jint) attr.max_qp;
    vals[2] = (jint) attr.max_cq;
    (*env)->SetIntArrayRegion(env, result, 0, 3, vals);
    return result;
}

JNIEXPORT jlong JNICALL Java_io_netty_channel_rdma_Native_ibvAllocPd
  (JNIEnv* env, jclass clazz, jlong contextHandle) {
    struct ibv_context* ctx = (struct ibv_context*) jlong_to_pointer(contextHandle);
    if (ctx == NULL) {
        return 0;
    }
    struct ibv_pd* pd = ibv_alloc_pd(ctx);
    return pointer_to_jlong(pd);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_ibvDeallocPd
  (JNIEnv* env, jclass clazz, jlong pdHandle) {
    struct ibv_pd* pd = (struct ibv_pd*) jlong_to_pointer(pdHandle);
    if (pd == NULL) {
        return -1;
    }
    return (jint) ibv_dealloc_pd(pd);
}

JNIEXPORT jlong JNICALL Java_io_netty_channel_rdma_Native_ibvCreateCq
  (JNIEnv* env, jclass clazz, jlong contextHandle, jint cqeSize, jlong compChannelHandle, jint compVector) {
    struct ibv_context* ctx = (struct ibv_context*) jlong_to_pointer(contextHandle);
    if (ctx == NULL) {
        return 0;
    }
    struct ibv_comp_channel* channel = (struct ibv_comp_channel*) jlong_to_pointer(compChannelHandle);
    struct ibv_cq* cq = ibv_create_cq(ctx, cqeSize, NULL, channel, compVector);
    return pointer_to_jlong(cq);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_ibvDestroyCq
  (JNIEnv* env, jclass clazz, jlong cqHandle) {
    struct ibv_cq* cq = (struct ibv_cq*) jlong_to_pointer(cqHandle);
    if (cq == NULL) {
        return -1;
    }
    return (jint) ibv_destroy_cq(cq);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_ibvPollCq
  (JNIEnv* env, jclass clazz, jlong cqHandle, jlong wcArrayAddress, jint maxWc) {
    struct ibv_cq* cq = (struct ibv_cq*) jlong_to_pointer(cqHandle);
    if (cq == NULL) {
        return -1;
    }
    struct ibv_wc* wc_array = (struct ibv_wc*) jlong_to_pointer(wcArrayAddress);
    int num = ibv_poll_cq(cq, maxWc, wc_array);
    return (jint) num;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_ibvReqNotifyCq
  (JNIEnv* env, jclass clazz, jlong cqHandle, jint solicitedOnly) {
    struct ibv_cq* cq = (struct ibv_cq*) jlong_to_pointer(cqHandle);
    if (cq == NULL) {
        return -1;
    }
    return (jint) ibv_req_notify_cq(cq, solicitedOnly);
}

JNIEXPORT jlong JNICALL Java_io_netty_channel_rdma_Native_ibvGetCqEvent
  (JNIEnv* env, jclass clazz, jlong compChannelHandle) {
    struct ibv_comp_channel* channel = (struct ibv_comp_channel*) jlong_to_pointer(compChannelHandle);
    if (channel == NULL) {
        return 0;
    }
    struct ibv_cq* cq;
    void* ctx;
    if (ibv_get_cq_event(channel, &cq, &ctx) != 0) {
        return 0;
    }
    return pointer_to_jlong(cq);
}

JNIEXPORT void JNICALL Java_io_netty_channel_rdma_Native_ibvAckCqEvents
  (JNIEnv* env, jclass clazz, jlong cqHandle, jint numEvents) {
    struct ibv_cq* cq = (struct ibv_cq*) jlong_to_pointer(cqHandle);
    if (cq != NULL) {
        ibv_ack_cq_events(cq, numEvents);
    }
}

JNIEXPORT jlong JNICALL Java_io_netty_channel_rdma_Native_ibvCreateCompChannel
  (JNIEnv* env, jclass clazz, jlong contextHandle) {
    struct ibv_context* ctx = (struct ibv_context*) jlong_to_pointer(contextHandle);
    if (ctx == NULL) {
        return 0;
    }
    struct ibv_comp_channel* channel = ibv_create_comp_channel(ctx);
    return pointer_to_jlong(channel);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_ibvDestroyCompChannel
  (JNIEnv* env, jclass clazz, jlong compChannelHandle) {
    struct ibv_comp_channel* channel = (struct ibv_comp_channel*) jlong_to_pointer(compChannelHandle);
    if (channel == NULL) {
        return -1;
    }
    return (jint) ibv_destroy_comp_channel(channel);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_ibvGetCompChannelFd
  (JNIEnv* env, jclass clazz, jlong compChannelHandle) {
    struct ibv_comp_channel* channel = (struct ibv_comp_channel*) jlong_to_pointer(compChannelHandle);
    if (channel == NULL) {
        return -1;
    }
    return (jint) channel->fd;
}

JNIEXPORT jlong JNICALL Java_io_netty_channel_rdma_Native_ibvCreateQp
  (JNIEnv* env, jclass clazz, jlong pdHandle, jint qpType, jint maxSendWr, jint maxRecvWr,
   jint maxSendSge, jint maxRecvSge, jint maxInlineData, jlong sendCqHandle, jlong recvCqHandle) {
    struct ibv_pd* pd = (struct ibv_pd*) jlong_to_pointer(pdHandle);
    if (pd == NULL) {
        return 0;
    }
    struct ibv_cq* sendCq = (struct ibv_cq*) jlong_to_pointer(sendCqHandle);
    struct ibv_cq* recvCq = (struct ibv_cq*) jlong_to_pointer(recvCqHandle);

    struct ibv_qp_init_attr init_attr;
    memset(&init_attr, 0, sizeof(init_attr));
    init_attr.qp_type = (enum ibv_qp_type) qpType;
    init_attr.send_cq = sendCq;
    init_attr.recv_cq = recvCq;
    init_attr.cap.max_send_wr = maxSendWr;
    init_attr.cap.max_recv_wr = maxRecvWr;
    init_attr.cap.max_send_sge = maxSendSge;
    init_attr.cap.max_recv_sge = maxRecvSge;
    init_attr.cap.max_inline_data = maxInlineData;
    init_attr.sq_sig_all = 0;

    struct ibv_qp* qp = ibv_create_qp(pd, &init_attr);
    if (qp == NULL) {
        return 0;
    }
    // Return the QP number encoded in the handle so the Java side can use it.
    // We use the pointer value as the handle; the QP number is queried separately.
    return pointer_to_jlong(qp);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_ibvDestroyQp
  (JNIEnv* env, jclass clazz, jlong qpHandle) {
    struct ibv_qp* qp = (struct ibv_qp*) jlong_to_pointer(qpHandle);
    if (qp == NULL) {
        return -1;
    }
    return (jint) ibv_destroy_qp(qp);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_ibvModifyQp
  (JNIEnv* env, jclass clazz, jlong qpHandle, jint newState, jint attrMask,
   jint destQpn, jint qkey, jint port, jint accessFlags, jint pathMtu,
   jint rqPsn, jint sqPsn, jint maxDestRdAtomic, jint minRnrTimer,
   jint maxRdAtomic, jint timeout) {
    struct ibv_qp* qp = (struct ibv_qp*) jlong_to_pointer(qpHandle);
    if (qp == NULL) {
        return -1;
    }
    struct ibv_qp_attr attr;
    memset(&attr, 0, sizeof(attr));
    attr.qp_state = (enum ibv_qp_state) newState;
    attr.qp_access_flags = accessFlags;
    attr.port_num = port;
    attr.path_mtu = (enum ibv_mtu) pathMtu;
    attr.dest_qp_num = destQpn;
    attr.rq_psn = rqPsn;
    attr.sq_psn = sqPsn;
    attr.max_dest_rd_atomic = maxDestRdAtomic;
    attr.min_rnr_timer = minRnrTimer;
    attr.max_rd_atomic = maxRdAtomic;
    attr.timeout = timeout;
    attr.qkey = qkey;
    return (jint) ibv_modify_qp(qp, &attr, (int) attrMask);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_ibvQueryQpState
  (JNIEnv* env, jclass clazz, jlong qpHandle) {
    struct ibv_qp* qp = (struct ibv_qp*) jlong_to_pointer(qpHandle);
    if (qp == NULL) {
        return -1;
    }
    struct ibv_qp_attr attr;
    struct ibv_qp_init_attr init_attr;
    if (ibv_query_qp(qp, &attr, IBV_QP_STATE, &init_attr) != 0) {
        return -1;
    }
    return (jint) attr.qp_state;
}

JNIEXPORT jlong JNICALL Java_io_netty_channel_rdma_Native_ibvRegMr
  (JNIEnv* env, jclass clazz, jlong pdHandle, jlong bufAddr, jint length, jint accessFlags) {
    struct ibv_pd* pd = (struct ibv_pd*) jlong_to_pointer(pdHandle);
    if (pd == NULL) {
        return 0;
    }
    void* addr = jlong_to_pointer(bufAddr);
    struct ibv_mr* mr = ibv_reg_mr(pd, addr, (size_t) length, (int) accessFlags);
    return pointer_to_jlong(mr);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_ibvDeregMr
  (JNIEnv* env, jclass clazz, jlong mrHandle) {
    struct ibv_mr* mr = (struct ibv_mr*) jlong_to_pointer(mrHandle);
    if (mr == NULL) {
        return -1;
    }
    return (jint) ibv_dereg_mr(mr);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_ibvMrLkey
  (JNIEnv* env, jclass clazz, jlong mrHandle) {
    struct ibv_mr* mr = (struct ibv_mr*) jlong_to_pointer(mrHandle);
    if (mr == NULL) {
        return -1;
    }
    return (jint) mr->lkey;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_ibvMrRkey
  (JNIEnv* env, jclass clazz, jlong mrHandle) {
    struct ibv_mr* mr = (struct ibv_mr*) jlong_to_pointer(mrHandle);
    if (mr == NULL) {
        return -1;
    }
    return (jint) mr->rkey;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_ibvPostSend
  (JNIEnv* env, jclass clazz, jlong qpHandle, jbyte opcode, jlong wrId, jlong sgListAddr,
   jint numSge, jlong remoteAddr, jint rkey, jint sendFlags, jint immData) {
    struct ibv_qp* qp = (struct ibv_qp*) jlong_to_pointer(qpHandle);
    if (qp == NULL) {
        return -1;
    }
    struct ibv_send_wr wr;
    memset(&wr, 0, sizeof(wr));
    wr.wr_id = (uint64_t) wrId;
    wr.opcode = (enum ibv_wr_opcode) opcode;
    wr.send_flags = (int) sendFlags;
    wr.sg_list = (struct ibv_sge*) jlong_to_pointer(sgListAddr);
    wr.num_sge = numSge;
    if (opcode == IBV_WR_RDMA_WRITE || opcode == IBV_WR_RDMA_READ) {
        wr.wr.rdma.remote_addr = (uint64_t) remoteAddr;
        wr.wr.rdma.rkey = (uint32_t) rkey;
    }
    if (opcode == IBV_WR_SEND_WITH_IMM) {
        wr.imm_data = (uint32_t) immData;
    }
    struct ibv_send_wr* bad_wr;
    return (jint) ibv_post_send(qp, &wr, &bad_wr);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_ibvPostRecv
  (JNIEnv* env, jclass clazz, jlong qpHandle, jlong wrId, jlong sgListAddr, jint numSge) {
    struct ibv_qp* qp = (struct ibv_qp*) jlong_to_pointer(qpHandle);
    if (qp == NULL) {
        return -1;
    }
    struct ibv_recv_wr wr;
    memset(&wr, 0, sizeof(wr));
    wr.wr_id = (uint64_t) wrId;
    wr.sg_list = (struct ibv_sge*) jlong_to_pointer(sgListAddr);
    wr.num_sge = numSge;
    struct ibv_recv_wr* bad_wr;
    return (jint) ibv_post_recv(qp, &wr, &bad_wr);
}

// ---- RDMA CM ----

JNIEXPORT jlong JNICALL Java_io_netty_channel_rdma_Native_rdmaCreateEventChannel
  (JNIEnv* env, jclass clazz) {
    struct rdma_event_channel* channel = rdma_create_event_channel();
    return pointer_to_jlong(channel);
}

JNIEXPORT void JNICALL Java_io_netty_channel_rdma_Native_rdmaDestroyEventChannel
  (JNIEnv* env, jclass clazz, jlong channelHandle) {
    struct rdma_event_channel* channel = (struct rdma_event_channel*) jlong_to_pointer(channelHandle);
    if (channel != NULL) {
        rdma_destroy_event_channel(channel);
    }
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_rdmaGetEventChannelFd
  (JNIEnv* env, jclass clazz, jlong channelHandle) {
    struct rdma_event_channel* channel = (struct rdma_event_channel*) jlong_to_pointer(channelHandle);
    if (channel == NULL) {
        return -1;
    }
    return (jint) channel->fd;
}

JNIEXPORT jlong JNICALL Java_io_netty_channel_rdma_Native_rdmaCreateId
  (JNIEnv* env, jclass clazz, jlong eventChannelHandle) {
    struct rdma_event_channel* channel = (struct rdma_event_channel*) jlong_to_pointer(eventChannelHandle);
    if (channel == NULL) {
        return 0;
    }
    struct rdma_cm_id* id;
    if (rdma_create_id(channel, &id, NULL, RDMA_PS_TCP) != 0) {
        return 0;
    }
    return pointer_to_jlong(id);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_rdmaDestroyId
  (JNIEnv* env, jclass clazz, jlong cmIdHandle) {
    struct rdma_cm_id* id = (struct rdma_cm_id*) jlong_to_pointer(cmIdHandle);
    if (id == NULL) {
        return -1;
    }
    return (jint) rdma_destroy_id(id);
}

JNIEXPORT jintArray JNICALL Java_io_netty_channel_rdma_Native_rdmaGetCmEvent
  (JNIEnv* env, jclass clazz, jlong eventChannelHandle) {
    struct rdma_event_channel* channel = (struct rdma_event_channel*) jlong_to_pointer(eventChannelHandle);
    if (channel == NULL) {
        return NULL;
    }
    struct rdma_cm_event* event;
    if (rdma_get_cm_event(channel, &event) != 0) {
        return NULL;
    }
    jintArray result = (*env)->NewIntArray(env, 2);
    if (result == NULL) {
        rdma_ack_cm_event(event);
        return NULL;
    }
    jint vals[2];
    vals[0] = (jint) event->event;
    vals[1] = (jint) (intptr_t) event->id;
    (*env)->SetIntArrayRegion(env, result, 0, 2, vals);
    // Note: the caller must ack the event.
    // We store the event pointer in a thread-local or return it as part of the array.
    // For simplicity, we ack here.
    rdma_ack_cm_event(event);
    return result;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_rdmaAckCmEvent
  (JNIEnv* env, jclass clazz, jlong eventHandle) {
    // Events are acked in rdmaGetCmEvent for now.
    return 0;
}

JNIEXPORT jlong JNICALL Java_io_netty_channel_rdma_Native_rdmaGetCmEventId
  (JNIEnv* env, jclass clazz, jintArray eventData) {
    // Not used currently - events are acked inline.
    return 0;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_rdmaResolveAddr
  (JNIEnv* env, jclass clazz, jlong cmIdHandle, jbyteArray srcAddr, jbyteArray dstAddr, jint timeoutMs) {
    struct rdma_cm_id* id = (struct rdma_cm_id*) jlong_to_pointer(cmIdHandle);
    if (id == NULL) {
        return -1;
    }
    // For simplicity, we use rdma_resolve_addr with NULL src (let the system pick).
    // A full implementation would parse the byte arrays into sockaddr structures.
    return (jint) rdma_resolve_addr(id, NULL, NULL, timeoutMs);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_rdmaResolveRoute
  (JNIEnv* env, jclass clazz, jlong cmIdHandle, jint timeoutMs) {
    struct rdma_cm_id* id = (struct rdma_cm_id*) jlong_to_pointer(cmIdHandle);
    if (id == NULL) {
        return -1;
    }
    return (jint) rdma_resolve_route(id, timeoutMs);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_rdmaBindAddr
  (JNIEnv* env, jclass clazz, jlong cmIdHandle, jbyteArray addr) {
    struct rdma_cm_id* id = (struct rdma_cm_id*) jlong_to_pointer(cmIdHandle);
    if (id == NULL) {
        return -1;
    }
    // A full implementation would parse the byte array.
    return -1;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_rdmaListen
  (JNIEnv* env, jclass clazz, jlong cmIdHandle, jint backlog) {
    struct rdma_cm_id* id = (struct rdma_cm_id*) jlong_to_pointer(cmIdHandle);
    if (id == NULL) {
        return -1;
    }
    return (jint) rdma_listen(id, backlog);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_rdmaConnect
  (JNIEnv* env, jclass clazz, jlong cmIdHandle, jint qpNum, jint qkey) {
    struct rdma_cm_id* id = (struct rdma_cm_id*) jlong_to_pointer(cmIdHandle);
    if (id == NULL) {
        return -1;
    }
    struct rdma_conn_param param;
    memset(&param, 0, sizeof(param));
    param.qp_num = qpNum;
    return (jint) rdma_connect(id, &param);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_rdmaAccept
  (JNIEnv* env, jclass clazz, jlong cmIdHandle, jint qpNum, jint qkey) {
    struct rdma_cm_id* id = (struct rdma_cm_id*) jlong_to_pointer(cmIdHandle);
    if (id == NULL) {
        return -1;
    }
    struct rdma_conn_param param;
    memset(&param, 0, sizeof(param));
    param.qp_num = qpNum;
    return (jint) rdma_accept(id, &param);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_rdmaReject
  (JNIEnv* env, jclass clazz, jlong cmIdHandle, jbyteArray reason) {
    struct rdma_cm_id* id = (struct rdma_cm_id*) jlong_to_pointer(cmIdHandle);
    if (id == NULL) {
        return -1;
    }
    return (jint) rdma_reject(id, NULL, 0);
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_rdmaDisconnect
  (JNIEnv* env, jclass clazz, jlong cmIdHandle) {
    struct rdma_cm_id* id = (struct rdma_cm_id*) jlong_to_pointer(cmIdHandle);
    if (id == NULL) {
        return -1;
    }
    return (jint) rdma_disconnect(id);
}

JNIEXPORT jlong JNICALL Java_io_netty_channel_rdma_Native_rdmaCreateQp
  (JNIEnv* env, jclass clazz, jlong cmIdHandle, jlong pdHandle, jlong sendCqHandle, jlong recvCqHandle,
   jint maxSendWr, jint maxRecvWr, jint maxSendSge, jint maxRecvSge, jint maxInlineData) {
    struct rdma_cm_id* id = (struct rdma_cm_id*) jlong_to_pointer(cmIdHandle);
    if (id == NULL) {
        return 0;
    }
    struct ibv_pd* pd = (struct ibv_pd*) jlong_to_pointer(pdHandle);
    struct ibv_cq* sendCq = (struct ibv_cq*) jlong_to_pointer(sendCqHandle);
    struct ibv_cq* recvCq = (struct ibv_cq*) jlong_to_pointer(recvCqHandle);

    struct ibv_qp_init_attr init_attr;
    memset(&init_attr, 0, sizeof(init_attr));
    init_attr.qp_context = id;
    init_attr.send_cq = sendCq;
    init_attr.recv_cq = recvCq;
    init_attr.sq_sig_all = 0;
    init_attr.cap.max_send_wr = maxSendWr;
    init_attr.cap.max_recv_wr = maxRecvWr;
    init_attr.cap.max_send_sge = maxSendSge;
    init_attr.cap.max_recv_sge = maxRecvSge;
    init_attr.cap.max_inline_data = maxInlineData;
    init_attr.qp_type = IBV_QPT_RC;

    if (rdma_create_qp(id, pd, &init_attr) != 0) {
        return 0;
    }
    return pointer_to_jlong(id->qp);
}

// ---- eventfd ----

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_blockingEventFd
  (JNIEnv* env, jclass clazz) {
    int fd = eventfd(0, EFD_NONBLOCK | EFD_CLOEXEC);
    return (jint) fd;
}

JNIEXPORT void JNICALL Java_io_netty_channel_rdma_Native_eventFdWrite
  (JNIEnv* env, jclass clazz, jint fd, jlong value) {
    uint64_t val = (uint64_t) value;
    // Retry on EINTR
    ssize_t ret;
    do {
        ret = write(fd, &val, sizeof(val));
    } while (ret < 0 && errno == EINTR);
}

// ---- Utility ----

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_createFile
  (JNIEnv* env, jclass clazz, jstring name) {
    const char* path = (*env)->GetStringUTFChars(env, name, NULL);
    if (path == NULL) {
        return -1;
    }
    int fd = open(path, O_CREAT | O_EXCL, 0644);
    if (fd >= 0) {
        close(fd);
    }
    (*env)->ReleaseStringUTFChars(env, name, path);
    return fd;
}

JNIEXPORT jint JNICALL Java_io_netty_channel_rdma_Native_registerUnix
  (JNIEnv* env, jclass clazz) {
    register_unix_called = 1;
    return 0;
}

// ---- Library initialization and registration ----

static jint netty_rdma_JNI_OnLoad(JNIEnv* env, const char* packagePrefix) {
    if (packagePrefix != NULL) {
        staticPackagePrefix = strdup(packagePrefix);
    }
    // Register the statically referenced methods.
    JNINativeMethod staticallyMethods[] = {
        { "sizeofIbvWc", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_sizeofIbvWc },
        { "sizeofIbvSge", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_sizeofIbvSge },
        { "sizeofIbvSendWr", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_sizeofIbvSendWr },
        { "sizeofIbvRecvWr", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_sizeofIbvRecvWr },
        { "ibvWcOffsetofWrId", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcOffsetofWrId },
        { "ibvWcOffsetofStatus", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcOffsetofStatus },
        { "ibvWcOffsetofOpcode", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcOffsetofOpcode },
        { "ibvWcOffsetofByteLen", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcOffsetofByteLen },
        { "ibvWcOffsetofImmData", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcOffsetofImmData },
        { "ibvWcOffsetofQpNum", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcOffsetofQpNum },
        { "ibvSgeOffsetofAddr", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvSgeOffsetofAddr },
        { "ibvSgeOffsetofLength", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvSgeOffsetofLength },
        { "ibvSgeOffsetofLkey", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvSgeOffsetofLkey },
        { "ibvWrSend", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWrSend },
        { "ibvWrRdmaWrite", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWrRdmaWrite },
        { "ibvWrRdmaRead", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWrRdmaRead },
        { "ibvWrSendWithImm", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWrSendWithImm },
        { "ibvWcSend", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcSend },
        { "ibvWcRdmaWrite", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcRdmaWrite },
        { "ibvWcRdmaRead", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcRdmaRead },
        { "ibvWcRecv", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcRecv },
        { "ibvWcRecvRdmaWithImm", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcRecvRdmaWithImm },
        { "ibvWcSuccess", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcSuccess },
        { "ibvWcWrFlushErr", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcWrFlushErr },
        { "ibvWcRnrRetryErr", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcRnrRetryErr },
        { "ibvWcRetryErr", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcRetryErr },
        { "ibvWcLocAccessErr", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcLocAccessErr },
        { "ibvWcRemAccessErr", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcRemAccessErr },
        { "ibvWcLocQpOpErr", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcLocQpOpErr },
        { "ibvWcRemOpErr", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvWcRemOpErr },
        { "ibvSendSignaled", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvSendSignaled },
        { "ibvSendInline", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvSendInline },
        { "ibvSendFence", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvSendFence },
        { "ibvAccessLocalWrite", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvAccessLocalWrite },
        { "ibvAccessRemoteWrite", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvAccessRemoteWrite },
        { "ibvAccessRemoteRead", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvAccessRemoteRead },
        { "ibvAccessRemoteAtomic", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvAccessRemoteAtomic },
        { "ibvAccessMwBind", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvAccessMwBind },
        { "ibvQpStateReset", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpStateReset },
        { "ibvQpStateInit", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpStateInit },
        { "ibvQpStateRtr", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpStateRtr },
        { "ibvQpStateRts", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpStateRts },
        { "ibvQpStateSqd", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpStateSqd },
        { "ibvQpStateSqdr", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpStateSqdr },
        { "ibvQpStateError", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpStateError },
        { "ibvQpTypeRc", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpTypeRc },
        { "ibvQpTypeUd", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpTypeUd },
        { "ibvQpAttrState", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrState },
        { "ibvQpAttrPkeyIndex", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrPkeyIndex },
        { "ibvQpAttrPort", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrPort },
        { "ibvQpAttrAccessFlags", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrAccessFlags },
        { "ibvQpAttrQkey", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrQkey },
        { "ibvQpAttrDestQpn", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrDestQpn },
        { "ibvQpAttrAhAttr", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrAhAttr },
        { "ibvQpAttrPathMtu", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrPathMtu },
        { "ibvQpAttrRqPsn", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrRqPsn },
        { "ibvQpAttrSqPsn", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrSqPsn },
        { "ibvQpAttrMaxDestRdAtomic", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrMaxDestRdAtomic },
        { "ibvQpAttrMinRnrTimer", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrMinRnrTimer },
        { "ibvQpAttrMaxRdAtomic", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrMaxRdAtomic },
        { "ibvQpAttrTimeout", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_ibvQpAttrTimeout },
        { "rdmaCmEventAddrResolved", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventAddrResolved },
        { "rdmaCmEventAddrError", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventAddrError },
        { "rdmaCmEventRouteResolved", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventRouteResolved },
        { "rdmaCmEventRouteError", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventRouteError },
        { "rdmaCmEventConnectRequest", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventConnectRequest },
        { "rdmaCmEventConnectResponse", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventConnectResponse },
        { "rdmaCmEventConnectError", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventConnectError },
        { "rdmaCmEventUnreachable", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventUnreachable },
        { "rdmaCmEventRejected", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventRejected },
        { "rdmaCmEventEstablished", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventEstablished },
        { "rdmaCmEventDisconnected", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventDisconnected },
        { "rdmaCmEventDeviceRemoval", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventDeviceRemoval },
        { "rdmaCmEventMulticastJoin", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventMulticastJoin },
        { "rdmaCmEventMulticastError", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventMulticastError },
        { "rdmaCmEventAddrChange", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventAddrChange },
        { "rdmaCmEventTimeWaitExit", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_rdmaCmEventTimeWaitExit },
        { "pageSize", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_pageSize },
        { "sizeofSockaddrIn", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_sizeofSockaddrIn },
        { "sizeofSockaddrIn6", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_sizeofSockaddrIn6 },
        { "sizeofSockaddrStorage", "()I", (void*) Java_io_netty_channel_rdma_NativeStaticallyReferencedJniMethods_sizeofSockaddrStorage },
    };
    size_t numStatically = sizeof(staticallyMethods) / sizeof(staticallyMethods[0]);
    if (netty_jni_util_register_natives(env, packagePrefix, STATICALLY_CLASSNAME,
                                        staticallyMethods, numStatically) != 0) {
        return JNI_ERR;
    }
    return NETTY_JNI_UTIL_JNI_VERSION;
}

static void netty_rdma_JNI_OnUnload(JNIEnv* env) {
    netty_jni_util_unregister_natives(env, staticPackagePrefix, STATICALLY_CLASSNAME);
    netty_jni_util_unregister_natives(env, staticPackagePrefix, NATIVE_CLASSNAME);

    if (staticPackagePrefix != NULL) {
        free((void*) staticPackagePrefix);
        staticPackagePrefix = NULL;
    }
}

// Invoked by the JVM when statically linked
JNIEXPORT jint JNI_OnLoad_netty_transport_native_rdma(JavaVM* vm, void* reserved) {
    return netty_jni_util_JNI_OnLoad(vm, reserved, LIBRARYNAME, netty_rdma_JNI_OnLoad);
}

// Invoked by the JVM when statically linked
JNIEXPORT void JNI_OnUnload_netty_transport_native_rdma(JavaVM* vm, void* reserved) {
    netty_jni_util_JNI_OnUnload(vm, reserved, netty_rdma_JNI_OnUnload);
}

#ifndef NETTY_RDMA_BUILD_STATIC
JNIEXPORT jint JNI_OnLoad(JavaVM* vm, void* reserved) {
    return netty_jni_util_JNI_OnLoad(vm, reserved, LIBRARYNAME, netty_rdma_JNI_OnLoad);
}

JNIEXPORT void JNI_OnUnload(JavaVM* vm, void* reserved) {
    netty_jni_util_JNI_OnUnload(vm, reserved, netty_rdma_JNI_OnUnload);
}
#endif /* NETTY_RDMA_BUILD_STATIC */
