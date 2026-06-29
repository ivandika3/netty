# Netty RDMA Transport Implementation Plan

## Overview

This document describes the plan to implement an RDMA transport for Netty,
modelled on the existing io_uring transport. RDMA (Remote Direct Memory Access)
provides kernel-bypass, zero-copy networking via InfiniBand or RoCE (RDMA over
Converged Ethernet). The implementation wraps libibverbs (verbs API) and
librdmacm (connection manager) behind Netty's IoHandler / IoHandle abstraction.

## Branch

`netty-rdma` (created from current HEAD)

---

## 1. Module Structure

Following the io_uring two-module split:

```
transport-classes-rdma/          Java classes, no native code
transport-native-rdma/           JNI C code, native library (libibverbs + librdmacm)
```

### 1.1 Parent POM Registration

Add two entries to the `<modules>` section of `pom.xml`:

```xml
<module>transport-classes-rdma</module>
<module>transport-native-rdma</module>
```

### 1.2 transport-classes-rdma/pom.xml

Parallels `transport-classes-io_uring/pom.xml`:

- groupId: `io.netty`
- artifactId: `netty-transport-classes-rdma`
- parent: `netty-parent` 4.2.16.Final-SNAPSHOT
- dependencies: `netty-common`, `netty-buffer`, `netty-transport`,
  `netty-transport-native-unix-common`
- Java 9+ (same as io_uring classes module)
- module-info via `io.github.dmlloyd.module-info` plugin

### 1.3 transport-native-rdma/pom.xml

Parallels `transport-native-io_uring/pom.xml`:

- groupId: `io.netty`
- artifactId: `netty-transport-native-rdma`
- Linux-only profile with hawtjni-maven-plugin for native compilation
- JNI linker flags: `-libverbs -lrdmacm` plus unix-common static lib
- Fragment-Host: `io.netty.transport-classes-rdma`
- Cross-compile profiles for aarch64, riscv64 (same pattern)

---

## 2. Java Package: `io.netty.channel.rdma`

All Java classes live in `io.netty.channel.rdma`.

### 2.1 File Inventory (transport-classes-rdma)

```
src/main/java/io/netty/channel/rdma/
    package-info.java
    Rdma.java                              Availability check + feature flags
    RdmaChannelOption.java                 RDMA-specific ChannelOption definitions
    RdmaIoHandler.java                     Implements IoHandler (event loop driver)
    RdmaIoHandlerConfig.java               Configuration for RdmaIoHandler
    RdmaIoHandle.java                      Marker interface extends IoHandle
    RdmaIoOps.java                         Implements IoOps (work request descriptor)
    RdmaIoEvent.java                       Implements IoEvent (work completion wrapper)
    RdmaIoOpsFactory.java                  Static factory methods for RdmaIoOps
    Native.java                            JNI bridge, constants, library loader
    NativeStaticallyReferencedJniMethods.java  Compile-time JNI constants
    PendingOpMap.java                      Slow-path wr_id correlation (adapted from io_uring)
    UserData.java                          Pack/unpack (registrationId, opcode, data) into 64-bit
    CompletionCallback.java                Callback interface for CQE processing
    RdmaEndpoint.java                      Wraps QP handle, CQ handle, PD handle
    RdmaMemoryRegion.java                  Represents a registered MR (addr, length, lkey, rkey)
    RdmaBufferPool.java                    Pre-registered memory pool allocator
    RdmaByteBufAllocator.java              ByteBufAllocator backed by RdmaBufferPool
    RdmaRecvByteAllocatorHandle.java       RecvByteBufAllocator.Handle for RDMA
    AbstractRdmaChannel.java               Base channel, extends AbstractChannel
    AbstractRdmaServerChannel.java         Base server channel
    AbstractRdmaStreamChannel.java         Stream (SEND/RECV) channel implementation
    RdmaChannel.java                       Public channel interface (extends DuplexChannel)
    RdmaServerChannel.java                 Public server channel interface
    RdmaSocketChannel.java                 TCP-like RDMA stream channel (concrete)
    RdmaServerSocketChannel.java           RDMA server channel (concrete)
    RdmaSocketChannelConfig.java           Channel config for stream channels
    RdmaServerSocketChannelConfig.java     Channel config for server channels
    RdmaChannelConfig.java                 Base config interface
    RdmaCmEvent.java                       Wraps rdma_cm_event struct
    RdmaCmEventType.java                   Enum for RDMA_CM_EVENT_* constants

src/main/resources/META-INF/native-image/io.netty/netty-transport-classes-rdma/
    reflect-config.json
    jni-config.json
    native-image.properties
    resource-config.json
```

### 2.2 File Inventory (transport-native-rdma)

```
src/main/c/
    netty_rdma.h                           Common includes and macros
    netty_rdma_native.c                    JNI: device/PD/CQ/QP/MR management, post_send/recv, poll_cq
    netty_rdma_cm.c                        JNI: rdmacm wrappers (create_id, bind, listen, connect, accept, events)
    netty_rdma_cm.h
    netty_rdma_verbs.h                     Verbs struct offset definitions for Java-side access
```

---

## 3. Implementation Phases

### Phase 1: Skeleton + Build Infrastructure

**Goal:** Two new Maven modules that compile, register in parent POM, and
produce empty JARs. No native code yet.

Tasks:
1. Create `transport-classes-rdma/` directory with `pom.xml`
2. Create `transport-native-rdma/` directory with `pom.xml`
3. Add both modules to root `pom.xml` `<modules>`
4. Add `package-info.java` with package-level doc
5. Create stub `Rdma.java` with `ensureAvailability()` that throws
   `UnsupportedOperationException("not yet implemented")`
6. Verify `mvn compile -pl transport-classes-rdma` succeeds

### Phase 2: Native JNI Layer (C)

**Goal:** C code that wraps libibverbs and librdmacm, callable from Java
via JNI. Must compile on a Linux system with `libibverbs-dev` and
`librdmacm-dev` installed.

#### 2.1 Verbs wrappers (`netty_rdma_native.c`)

JNI functions exposed to `Native.java`:

```
// Device + context
ibv_open_device(device_name) -> context_handle
ibv_close_device(context_handle)
ibv_get_device_list() -> String[]
ibv_query_device(context_handle) -> int[] (max_qp, max_cq, max_mr, etc.)

// Protection Domain
ibv_alloc_pd(context_handle) -> pd_handle
ibv_dealloc_pd(pd_handle)

// Completion Queue
ibv_create_cq(context_handle, cqe_size, comp_channel_handle, comp_vector) -> cq_handle
ibv_destroy_cq(cq_handle)
ibv_poll_cq(cq_handle, wc_array, max_wc) -> int (num_polled)
ibv_req_notify_cq(cq_handle, solicited_only) -> int
ibv_get_cq_event(comp_channel_handle, cq_handle_out) -> int

// Completion Channel
ibv_create_comp_channel(context_handle) -> comp_channel_handle
ibv_destroy_comp_channel(comp_channel_handle)
// (comp_channel fd is obtainable via ibv_get_comp_channel_fd)

// Queue Pair
ibv_create_qp(pd_handle, qp_cap, qp_type) -> qp_handle + cap_array
ibv_destroy_qp(qp_handle)
ibv_modify_qp(qp_handle, attr_mask, dest_qp_num, qkey, port, access_flags, ...) -> int
// State transitions: RESET -> INIT -> RTR -> RTS

// Memory Registration
ibv_reg_mr(pd_handle, buf_addr, length, access_flags) -> mr_handle + lkey + rkey
ibv_dereg_mr(mr_handle)

// Work Request Posting
ibv_post_send(qp_handle, opcode, wr_id, sg_list_addr, num_sge,
              remote_addr, rkey, flags, imm_data) -> int
ibv_post_recv(qp_handle, wr_id, sg_list_addr, num_sge) -> int
```

#### 2.2 CM wrappers (`netty_rdma_cm.c`)

JNI functions:

```
rdma_create_event_channel() -> channel_handle (+ fd)
rdma_destroy_event_channel(channel_handle)
rdma_get_cm_event(channel_handle) -> event_struct (event_type, id_handle, ...)
rdma_ack_cm_event(event_handle)
rdma_create_id(channel_handle) -> cm_id_handle
rdma_destroy_id(cm_id_handle)
rdma_bind_addr(cm_id_handle, port, addr_family, addr_bytes, addr_len) -> int
rdma_listen(cm_id_handle, backlog) -> int
rdma_connect(cm_id_handle, qp_handle, ...) -> int
rdma_accept(cm_id_handle, qp_handle, ...) -> int
rdma_reject(cm_id_handle, reason, reason_len) -> int
rdma_disconnect(cm_id_handle) -> int
rdma_resolve_addr(cm_id_handle, src_addr, dst_addr, timeout_ms) -> int
rdma_resolve_route(cm_id_handle, timeout_ms) -> int
rdma_create_qp(cm_id_handle, pd_handle, cq_handle, sq_cq_handle, cap) -> qp_handle
```

#### 2.3 Compile-time constants (`NativeStaticallyReferencedJniMethods.java`)

Same pattern as io_uring: static native methods called from the static
initializer of `Native.java` to fetch struct sizes, enum values, and
offsets at class-load time:

```
sizeofIbvWc()           -> sizeof(struct ibv_wc)
sizeofIbvSge()          -> sizeof(struct ibv_sge)
sizeofIbvSendWr()       -> sizeof(struct ibv_send_wr)
sizeofIbvRecvWr()       -> sizeof(struct ibv_recv_wr)
ibvWcOffsetofWrId()     -> offsetof(struct ibv_wc, wr_id)
ibvWcOffsetofStatus()   -> offsetof(struct ibv_wc, status)
ibvWcOffsetofOpcode()   -> offsetof(struct ibv_wc, opcode)
ibvWcOffsetofByteLen()  -> offsetof(struct ibv_wc, byte_len)
ibvWcOffsetofImmData()  -> offsetof(struct ibv_wc, imm_data)
ibvWcOffsetofQpNum()    -> offsetof(struct ibv_wc, qp_num)
ibvSgeOffsetofAddr()    -> offsetof(struct ibv_sge, addr)
ibvSgeOffsetofLength()  -> offsetof(struct ibv_sge, length)
ibvSgeOffsetofLkey()    -> offsetof(struct ibv_sge, lkey)
// Verbs opcodes
ibvWrSend()             -> IBV_WR_SEND
ibvWrRdmaWrite()        -> IBV_WR_RDMA_WRITE
ibvWrRdmaRead()         -> IBV_WR_RDMA_READ
ibvWrSendWithImm()      -> IBV_WR_SEND_WITH_IMM
// WC opcodes
ibvWcSend()             -> IBV_WC_SEND
ibvWcRdmaWrite()        -> IBV_WC_RDMA_WRITE
ibvWcRdmaRead()         -> IBV_WC_RDMA_READ
ibvWcRecv()             -> IBV_WC_RECV
ibvWcRecvRdmaWithImm()  -> IBV_WC_RECV_RDMA_WITH_IMM
// WC status
ibvWcSuccess()          -> IBV_WC_SUCCESS
ibvWcWrFlushErr()       -> IBV_WC_WR_FLUSH_ERR
// Send flags
ibvSendSignaled()       -> IBV_SEND_SIGNALED
ibvSendInline()         -> IBV_SEND_INLINE
ibvSendFence()          -> IBV_SEND_FENCE
// Access flags
ibvAccessLocalWrite()   -> IBV_ACCESS_LOCAL_WRITE
ibvAccessRemoteWrite()  -> IBV_ACCESS_REMOTE_WRITE
ibvAccessRemoteRead()   -> IBV_ACCESS_REMOTE_READ
ibvAccessRemoteAtomic() -> IBV_ACCESS_REMOTE_ATOMIC
// QP state transitions
ibvQpStateReset()       -> IBV_QPS_RESET
ibvQpStateInit()        -> IBV_QPS_INIT
ibvQpStateRtr()         -> IBV_QPS_RTR
ibvQpStateRts()         -> IBV_QPS_RTS
// CM event types
rdmaCmEventAddrResolved()  -> RDMA_CM_EVENT_ADDR_RESOLVED
rdmaCmEventRouteResolved() -> RDMA_CM_EVENT_ROUTE_RESOLVED
rdmaCmEventConnectRequest()-> RDMA_CM_EVENT_CONNECT_REQUEST
rdmaCmEventConnectResponse() -> RDMA_CM_EVENT_CONNECT_RESPONSE
rdmaCmEventEstablished()   -> RDMA_CM_EVENT_ESTABLISHED
rdmaCmEventDisconnected()  -> RDMA_CM_EVENT_DISCONNECTED
rdmaCmEventError()         -> RDMA_CM_EVENT_ADDR_ERROR
rdmaCmEventRejected()      -> RDMA_CM_EVENT_REJECTED
```

### Phase 3: Core Java I/O Engine

**Goal:** Implement the IoHandler, IoOps, IoEvent, and registration
machinery so that a single RdmaIoHandler can be created and run.

#### 3.1 `Rdma.java`

Static initializer that:
1. Loads the native library (`netty_transport_native_rdma_<arch>`)
2. Opens the first available RDMA device, allocates a PD
3. Creates a completion channel + CQ
4. Probes device capabilities
5. Stores `UNAVAILABILITY_CAUSE` if anything fails
6. Exposes feature flags (send_zc, remote_atomic, etc.)

#### 3.2 `Native.java`

All JNI native method declarations + static constants loaded from
`NativeStaticallyReferencedJniMethods`. Follows the exact pattern of
io_uring's `Native.java`:
- Static final int/byte constants for opcodes, flags, states
- `opToStr(byte op)` for logging
- Native method declarations matching the C functions in Phase 2

#### 3.3 `RdmaIoOps.java`

Implements `IoOps`. A Java-side representation of an RDMA work request.
Fields mirror `ibv_send_wr` / `ibv_recv_wr`:

```java
public final class RdmaIoOps implements IoOps {
    private final byte opcode;       // IBV_WR_SEND, IBV_WR_RDMA_WRITE, IBV_WR_RDMA_READ
    private final byte flags;        // IBV_SEND_SIGNALED, IBV_SEND_INLINE, IBV_SEND_FENCE
    private final short ioPrio;      // unused, reserved for future
    private final int qpHandle;      // QP handle (replaces fd in io_uring)
    private final long sgListAddr;   // address of SGE array in native memory
    private final int numSge;        // number of SGE entries
    private final int len;           // total length (for convenience)
    private final long remoteAddr;   // remote VA for RDMA_WRITE/READ
    private final int rkey;          // remote key for RDMA_WRITE/READ
    private final long data;         // wr_id correlation token
    private final int immData;       // immediate data for SEND_WITH_IMM
    // ... constructor + accessors

    // Factory methods (parallels IoUringIoOps.newSend, newRecv, etc.)
    static RdmaIoOps newSend(int qpHandle, long sgListAddr, int numSge, short data) { ... }
    static RdmaIoOps newSendWithImm(int qpHandle, long sgListAddr, int numSge,
                                     int immData, short data) { ... }
    static RdmaIoOps newRdmaWrite(int qpHandle, long sgListAddr, int numSge,
                                   long remoteAddr, int rkey, short data) { ... }
    static RdmaIoOps newRdmaRead(int qpHandle, long sgListAddr, int numSge,
                                  long remoteAddr, int rkey, short data) { ... }
    static RdmaIoOps newRecv(int qpHandle, long sgListAddr, int numSge, short data) { ... }
    static RdmaIoOps newCancel(byte flags, long wrId, short data) { ... }
}
```

#### 3.4 `RdmaIoEvent.java`

Implements `IoEvent`. Wraps `ibv_wc` fields:

```java
public final class RdmaIoEvent implements IoEvent {
    private byte opcode;     // IBV_WC_SEND, IBV_WC_RDMA_WRITE, IBV_WC_RDMA_READ, IBV_WC_RECV
    private int status;      // IBV_WC_SUCCESS, IBV_WC_WR_FLUSH_ERR, etc.
    private long wrId;       // correlation token
    private int byteLen;     // bytes transferred
    private int immData;     // immediate data (for RECV with immediate)
    private int qpNum;       // QP number
    // update() for object reuse (same pattern as IoUringIoEvent)
    // accessors
}
```

#### 3.5 `UserData.java`

Same 64-bit packing as io_uring:
```
  63             32 31      24 23      16 15       0
 [     id        ][ unused ][   op    ][   data    ]
```

#### 3.6 `PendingOpMap.java`

Adapted from io_uring's `PendingOpMap` for slow-path wr_id correlation
when userData doesn't fit in 16 bits. Same token-based scheme.

#### 3.7 `RdmaIoHandler.java`

Implements `IoHandler`. This is the central class, paralleling
`IoUringIoHandler`.

**Owned resources:**
- `ibv_comp_channel` fd (for blocking CQ event notification)
- `ibv_cq` handle (shared or per-channel)
- `eventfd` for cross-thread wakeup (same pattern as io_uring)
- `IntObjectMap<DefaultRdmaRegistration>` registration table
- `PendingOpMap` for slow-path
- CM event channel fd (for connection events)

**`run(IoHandlerContext)`:**
```
1. Poll CQ via Native.ibvPollCq() in a loop
2. If no completions and context.canBlock():
   a. Arm CQ notification: Native.ibvReqNotifyCq(cqHandle, 0)
   b. Block on epoll_wait(comp_channel_fd, cm_channel_fd, eventfd)
3. For each CQE: decode wr_id via UserData, look up registration, dispatch
4. If comp_channel fired: ibv_get_cq_event() + ibv_req_notify_cq()
5. If cm_channel fired: rdma_get_cm_event() + dispatch to server channels
6. If eventfd fired: read to clear
7. Return completion count
```

**`wakeup()`:**
Same eventfd-write pattern as `IoUringIoHandler.wakeup()`.

**`register(IoHandle)`:**
Same pattern: assigns a registration ID, stores in `IntObjectMap`,
returns `DefaultRdmaRegistration`.

**`DefaultRdmaRegistration` (inner class):**
Implements `IoRegistration`. `submit(IoOps)`:
- Fast path: pack userData into 64-bit, call `Native.ibvPostSend()` or
  `ibvPostRecv()` directly
- Slow path: allocate token from PendingOpMap, store mapping, post
- `cancel()`: post nothing, just mark cancelled (RDMA has no cancel
  verb; rely on QP drain + destroy)

**`RdmaIoHandlerConfig`:**
Configuration for CQ size, comp channel vector, max QPs per handler,
whether to use event-driven vs polling CQ mode.

#### 3.8 `RdmaIoHandle.java`

Marker interface extending `IoHandle`. Same as `IoUringIoHandle`.

### Phase 4: Memory Registration Layer

**Goal:** A ByteBufAllocator that produces buffers backed by pre-registered
memory regions, eliminating per-operation MR registration.

#### 4.1 `RdmaMemoryRegion.java`

```java
final class RdmaMemoryRegion {
    private final long mrHandle;   // ibv_mr* handle
    private final long address;    // base address
    private final int length;      // total length
    private final int lkey;        // local access key
    private final int rkey;        // remote access key (for RDMA_READ/WRITE)
    // accessors
}
```

#### 4.2 `RdmaBufferPool.java`

Manages a large pre-registered memory region and sub-allocates from it:

```java
final class RdmaBufferPool {
    private final RdmaMemoryRegion region;
    private final long baseAddress;
    private final int chunkSize;
    private final boolean[] allocated;  // bitmap of chunks
    // allocate(int size) -> (offset, lkey)
    // free(int offset)
    // expand() -> register additional MR
}
```

Strategy: Allocate a large contiguous buffer (e.g., 64MB), register it
with one `ibv_reg_mr()` call using `IBV_ACCESS_LOCAL_WRITE |
IBV_ACCESS_REMOTE_WRITE | IBV_ACCESS_REMOTE_READ`, then sub-allocate
fixed-size chunks. For buffers larger than the chunk size, fall back to
on-demand registration with an LRU cache.

#### 4.3 `RdmaByteBufAllocator.java`

Implements `ByteBufAllocator`. Wraps `RdmaBufferPool`:
- `directBuffer(int capacity)`: allocate from pool, return a
  `RdmaPooledByteBuf` that carries the lkey alongside the memory address
- The `RdmaPooledByteBuf` extends `UnpooledDirectByteBuf` (or a custom
  `AbstractByteBuf`) and exposes `lkey()` and `rkey()` for the SGE

### Phase 5: Channel Implementations

**Goal:** Working `RdmaSocketChannel` and `RdmaServerSocketChannel` that
can connect, accept, send, and receive using RDMA SEND/RECV semantics.

#### 5.1 `AbstractRdmaChannel.java`

Extends `AbstractChannel`, implements `RdmaIoHandle`.

**Fields (parallel to AbstractIoUringChannel):**
```java
final RdmaEndpoint endpoint;     // QP + CQ + PD handles
protected volatile boolean active;

// I/O state bit flags (same pattern)
private static final int POLL_IN_SCHEDULED = 1;
private static final int POLL_OUT_SCHEDULED = 1 << 2;
private static final int WRITE_SCHEDULED = 1 << 4;
private static final int READ_SCHEDULED = 1 << 5;
private static final int CONNECT_SCHEDULED = 1 << 6;

private short opsId = Short.MIN_VALUE;
private long readId;
private long writeId;
private boolean readPending;
private IoRegistration registration;
```

**`AbstractRdmaUnsafe` (inner class):**

Extends `AbstractUnsafe`, implements `RdmaIoHandle`.

`handle(IoRegistration, IoEvent)`:
```java
RdmaIoEvent event = (RdmaIoEvent) ioEvent;
byte op = event.opcode();
int status = event.status();
switch (op) {
    case Native.IBV_WC_RECV:
    case Native.IBV_WC_RECV_RDMA_WITH_IMM:
        readComplete(op, status, event.byteLen(), event.immData(), event.wrId());
        break;
    case Native.IBV_WC_SEND:
    case Native.IBV_WC_RDMA_WRITE:
    case Native.IBV_WC_RDMA_READ:
        writeComplete(op, status, event.wrId());
        break;
}
```

`doClose()`: Transition QP to ERROR state, drain CQ, destroy QP.

`doRegister()`: Register with IoEventLoop via `register(rdmaUnsafe)`.

#### 5.2 `AbstractRdmaStreamChannel.java`

Extends `AbstractRdmaChannel`, implements `DuplexChannel`.

**SEND/RECV model (TCP-like stream over RDMA):**

`scheduleRead0()`:
1. Allocate a ByteBuf from `RdmaByteBufAllocator`
2. Build an SGE: {addr = buf.memoryAddress(), length = buf.writableBytes(), lkey = buf.lkey()}
3. Post RECV work request: `Native.ibvPostRecv(qpHandle, wrId, sgeAddr, 1)`
4. Store `readBuffer` and `readId`

`scheduleWriteSingle(msg)`:
1. Get ByteBuf, ensure it's from `RdmaByteBufAllocator` (or copy)
2. Build SGE: {addr, length, lkey}
3. Post SEND: `Native.ibvPostSend(qpHandle, IBV_WR_SEND, wrId, sgeAddr, 1, IBV_SEND_SIGNALED)`
4. Store `writeId`

`readComplete()`:
1. If status != SUCCESS: handle error
2. `byteBuf.writerIndex(writerIndex + byteLen)`
3. Fire `channelRead(byteBuf)`
4. Post a new RECV to refill (RDMA requires receive buffers posted before data arrives)

`writeComplete()`:
1. If status != SUCCESS: handle error
2. `channelOutboundBuffer.removeBytes(byteLen)`

**Pre-posted receive buffer management:**

RDMA requires receive buffers to be posted before the sender writes. The
channel maintains a minimum number of pre-posted RECV work requests
(configurable via `RdmaChannelOption.RDMA_MIN_RECEIVE_BUFFERS`, default 8).
When a RECV completes, a new one is immediately posted to maintain the
watermark.

#### 5.3 `RdmaSocketChannel.java`

Concrete client channel. Constructor creates an `RdmaEndpoint`:
1. `ibv_create_qp()` with SEND/RECV capabilities
2. Transition QP: RESET -> INIT -> RTR -> RTS
3. On connect: use rdmacm `rdma_connect()` or manual QP state transition

#### 5.4 `RdmaServerSocketChannel.java`

Concrete server channel. Uses rdmacm event loop:
1. `rdma_create_id()` + `rdma_bind_addr()` + `rdma_listen()`
2. CM event channel monitored in `RdmaIoHandler.run()`
3. On `RDMA_CM_EVENT_CONNECT_REQUEST`:
   a. Create a new `RdmaSocketChannel` with a QP
   b. Post initial RECV buffers on the new channel
   c. `rdma_accept()` on the CM ID
4. On `RDMA_CM_EVENT_ESTABLISHED`: fire `channelActive` on the child channel

#### 5.5 `RdmaChannelOption.java`

```java
public final class RdmaChannelOption<T> extends ChannelOption<T> {
    // QP configuration
    public static final ChannelOption<Integer> RDMA_MAX_SEND_WR =
        valueOf(RdmaChannelOption.class, "RDMA_MAX_SEND_WR");
    public static final ChannelOption<Integer> RDMA_MAX_RECV_WR =
        valueOf(RdmaChannelOption.class, "RDMA_MAX_RECV_WR");
    public static final ChannelOption<Integer> RDMA_MAX_SEND_SGE =
        valueOf(RdmaChannelOption.class, "RDMA_MAX_SEND_SGE");
    public static final ChannelOption<Integer> RDMA_MAX_RECV_SGE =
        valueOf(RdmaChannelOption.class, "RDMA_MAX_RECV_SGE");
    public static final ChannelOption<Integer> RDMA_MAX_INLINE_DATA =
        valueOf(RdmaChannelOption.class, "RDMA_MAX_INLINE_DATA");

    // Receive buffer management
    public static final ChannelOption<Integer> RDMA_MIN_RECEIVE_BUFFERS =
        valueOf(RdmaChannelOption.class, "RDMA_MIN_RECEIVE_BUFFERS");
    public static final ChannelOption<Integer> RDMA_RECV_BUFFER_SIZE =
        valueOf(RdmaChannelOption.class, "RDMA_RECV_BUFFER_SIZE");

    // Memory registration
    public static final ChannelOption<Integer> RDMA_MR_POOL_SIZE =
        valueOf(RdmaChannelOption.class, "RDMA_MR_POOL_SIZE");
    public static final ChannelOption<Integer> RDMA_MR_CHUNK_SIZE =
        valueOf(RdmaChannelOption.class, "RDMA_MR_CHUNK_SIZE");

    // QP access flags
    public static final ChannelOption<Boolean> RDMA_REMOTE_WRITE =
        valueOf(RdmaChannelOption.class, "RDMA_REMOTE_WRITE");
    public static final ChannelOption<Boolean> RDMA_REMOTE_READ =
        valueOf(RdmaChannelOption.class, "RDMA_REMOTE_READ");
    public static final ChannelOption<Boolean> RDMA_REMOTE_ATOMIC =
        valueOf(RdmaChannelOption.class, "RDMA_REMOTE_ATOMIC");
}
```

### Phase 6: Connection Management (rdmacm)

**Goal:** Full connection lifecycle via librdmacm.

#### 6.1 Client connect flow

```
1. rdma_create_id(event_channel)
2. rdma_resolve_addr(cm_id, src_addr, dst_addr, timeout_ms)
3. Wait for RDMA_CM_EVENT_ADDR_RESOLVED
4. rdma_resolve_route(cm_id, timeout_ms)
5. Wait for RDMA_CM_EVENT_ROUTE_RESOLVED
6. rdma_create_qp(cm_id, pd, cq, cq, cap)
7. Post initial RECV buffers
8. rdma_connect(cm_id, conn_param)
9. Wait for RDMA_CM_EVENT_ESTABLISHED
10. Fire channelActive
```

The waiting is done via the CM event channel fd, which is monitored
alongside the CQ completion channel in `RdmaIoHandler.run()`.

On connect timeout: fire `ConnectTimeoutException` (same as io_uring).

#### 6.2 Server accept flow

```
1. rdma_create_id(listen_event_channel)
2. rdma_bind_addr(cm_id, port, addr)
3. rdma_listen(cm_id, backlog)
4. Loop: rdma_get_cm_event() on listen_event_channel
   - RDMA_CM_EVENT_CONNECT_REQUEST:
     a. Create child RdmaSocketChannel
     b. rdma_create_qp(child_cm_id, pd, cq, cq, cap)
     c. Post initial RECV buffers on child channel
     d. rdma_accept(child_cm_id, conn_param)
   - RDMA_CM_EVENT_ESTABLISHED (on child):
     a. Register child channel with IoEventLoop
     b. Fire channelActive
   - RDMA_CM_EVENT_DISCONNECTED (on child):
     a. Fire channelInactive
     b. Close channel
```

#### 6.3 `RdmaCmEvent.java`

```java
public final class RdmaCmEvent {
    private final int eventType;    // RDMA_CM_EVENT_*
    private final int status;       // 0 on success, errno on error
    private final long cmIdHandle;  // CM ID this event is for
    private final byte[] srcAddr;   // source address (for connect_request)
    private final byte[] dstAddr;   // destination address
    // accessors
}
```

### Phase 7: Public API + Factory Methods

**Goal:** User-facing API for creating RDMA channels and event loops.

#### 7.1 `RdmaSocketChannel.java`

```java
public class RdmaSocketChannel extends AbstractRdmaStreamChannel {
    public RdmaSocketChannel() { ... }     // creates new QP
    public RdmaSocketChannel(RdmaServerSocketChannel parent, RdmaEndpoint endpoint, long cmId) { ... }
}
```

#### 7.2 `RdmaServerSocketChannel.java`

```java
public class RdmaServerSocketChannel extends AbstractRdmaServerChannel {
    public RdmaServerSocketChannel() { ... }
}
```

#### 7.3 Factory methods on `RdmaIoHandler`

```java
public static IoHandlerFactory newFactory() { ... }
public static IoHandlerFactory newFactory(RdmaIoHandlerConfig config) { ... }
```

#### 7.4 Usage example

```java
EventLoopGroup group = new MultiThreadIoEventLoopGroup(
    RdmaIoHandler.newFactory());
try {
    RdmaServerSocketChannel server = new RdmaServerSocketChannel();
    ServerBootstrap b = new ServerBootstrap();
    b.group(group)
     .channel(RdmaServerSocketChannel.class)
     .childHandler(new ChannelInitializer<RdmaSocketChannel>() {
         @Override
         protected void initChannel(RdmaSocketChannel ch) {
             ch.pipeline().addLast(new MyHandler());
         }
     });
    ChannelFuture f = b.bind(port).sync();
    f.channel().closeFuture().sync();
} finally {
    group.shutdownGracefully();
}
```

### Phase 8: RDMA-Specific Extensions (One-Sided Operations)

**Goal:** Expose RDMA_WRITE and RDMA_READ for true zero-copy one-sided
operations.

#### 8.1 Extended channel interface

```java
public interface RdmaZeroCopyChannel extends Channel {
    /**
     * Write data directly to remote memory without involving the remote CPU.
     * Requires the remote address and rkey (obtained via out-of-band exchange).
     */
    ChannelFuture rdmaWrite(ByteBuf buf, long remoteAddr, int rkey);

    /**
     * Read data directly from remote memory without involving the remote CPU.
     */
    ChannelFuture rdmaRead(ByteBuf buf, long remoteAddr, int rkey);
}
```

#### 8.2 Implementation

`rdmaWrite()`: Submit `IBV_WR_RDMA_WRITE` with SGE pointing to local
buffer, `remote_addr` and `rkey` set. No RECV needed on the remote side.

`rdmaRead()`: Submit `IBV_WR_RDMA_READ` with SGE pointing to local
destination buffer, `remote_addr` and `rkey` set.

Both use the existing `writeComplete()` path for completion handling.

### Phase 9: Tests

**Goal:** Comprehensive test suite paralleling the io_uring test structure.

#### 9.1 Unit tests (transport-classes-rdma)

```
src/test/java/io/netty/channel/rdma/
    RdmaSocketEchoTest.java               Echo over RDMA SEND/RECV
    RdmaSocketStringEchoTest.java          String echo
    RdmaSocketConnectTest.java             Connect lifecycle
    RdmaSocketConnectionAttemptTest.java   Connection refused / timeout
    RdmaSocketHalfClosedTest.java          Half-close semantics
    RdmaSocketExceptionHandlingTest.java   Error handling
    RdmaSocketSslEchoTest.java             SSL over RDMA (if applicable)
    RdmaSocketGatheringWriteTest.java      Multiple SGE writes
    RdmaSocketAutoReadTest.java            Auto-read on/off
    RdmaSocketConditionalWritabilityTest.java  Writability threshold
    RdmaServerSocketChannelTest.java       Accept lifecycle
    RdmaRdmaWriteTest.java                 One-sided RDMA_WRITE
    RdmaRdmaReadTest.java                  One-sided RDMA_READ
    RdmaBufferPoolTest.java                Memory registration pool
    UserDataTest.java                      UserData pack/unpack
    PendingOpMapTest.java                  Slow-path correlation
    RdmaIoHandlerTest.java                 Handler lifecycle
    RdmaRegisterTest.java                  Registration/unregistration
    RdmaCustomIoHandleTest.java            Custom IoHandle support
```

#### 9.2 Test infrastructure

- Tests require RDMA hardware (SoftRoCE/rxe or real InfiniBand)
- Guard with `Rdma.isAvailable()` in test base class
- Reuse Netty's existing test utilities from `netty-testsuite` and
  `netty-transport` test-jar

#### 9.3 Integration with `IoUringSocketTestPermutation` pattern

Create `RdmaSocketTestPermutation.java` that provides test parameter
combinations, following the same pattern as the io_uring test permutation
class.

### Phase 10: Native Image + GraalVM Support

**Goal:** GraalVM native-image compatibility.

Create under
`transport-classes-rdma/src/main/resources/META-INF/native-image/io.netty/netty-transport-classes-rdma/`:

- `reflect-config.json`: Register `RdmaSocketChannel`,
  `RdmaServerSocketChannel` constructors
- `jni-config.json`: Register `Native` class for JNI access
- `native-image.properties`: Native image options
- `resource-config.json`: Resource patterns

---

## 4. Key Design Decisions

### 4.1 Why SEND/RECV as the default stream model?

RDMA SEND/RECV is the closest semantic match to TCP sockets. Both sides
actively participate in data transfer, and the existing Netty pipeline
(ChannelInboundHandler, ChannelOutboundHandler) maps directly. The
one-sided RDMA_WRITE/RDMA_READ operations are exposed as an extended
interface for advanced users who want true zero-copy without remote CPU
involvement.

### 4.2 Why pre-registered memory pool?

`ibv_reg_mr()` is expensive (kernel call, page pinning). Per-buffer
registration would dominate latency for small messages. A pre-registered
pool amortizes this cost: one `ibv_reg_mr()` for a large region, then
sub-allocate. The trade-off is memory is pinned (cannot be swapped) for
the lifetime of the pool, which is acceptable for high-performance
networking.

### 4.3 Why epoll in the IoHandler?

RDMA has two independent event sources:
1. CQ completion channel (data I/O completions)
2. CM event channel (connection lifecycle events)

Plus the eventfd for cross-thread wakeup. The `RdmaIoHandler.run()`
method uses `epoll_wait()` to multiplex these three fds, similar to how
`IoUringIoHandler` uses a single `io_uring_enter()` with eventfd.

### 4.4 Why no io_uring for the CQ polling?

While io_uring could theoretically poll the CQ fd, the verbs API already
provides efficient CQ polling via `ibv_poll_cq()` and event notification
via completion channels. Wrapping the CQ fd in io_uring would add
complexity without measurable benefit since `ibv_poll_cq()` is a
userspace operation (no syscall) when the CQ is not empty.

### 4.5 QP state management

Unlike sockets which are ready after `connect()`/`accept()`, QPs must be
explicitly transitioned through states:
- Client: RESET -> INIT -> RTR (ready to receive) -> RTS (ready to send)
- Server: RESET -> INIT -> RTR -> RTS (on accept)

This is handled internally in `AbstractRdmaChannel` and is transparent
to the user. The QP transitions happen during `doRegister()` and
`connectComplete()`.

---

## 5. Dependency Graph

```
Phase 1 (skeleton)
  |
  v
Phase 2 (native C) -----> Phase 3 (Java I/O engine)
                             |
                             +-------> Phase 4 (memory registration)
                             |              |
                             v              v
                          Phase 5 (channels) <----+
                             |
                             +-------> Phase 6 (CM connections)
                             |              |
                             v              v
                          Phase 7 (public API)
                             |
                             +-------> Phase 8 (one-sided RDMA)
                             |
                             v
                          Phase 9 (tests)
                             |
                             v
                          Phase 10 (native image)
```

Phases 2 and 3 can proceed in parallel once Phase 1 is done (C stubs
with Java stubs). Phase 4 can start once Phase 3's `Native.java` is
stable. Phase 5 depends on both 3 and 4. Phase 6 depends on 5. Phase 8
depends on 7.

---

## 6. Risk Areas

1. **Memory registration lifecycle**: Incorrect MR deregistration can
   cause NIC DMA to freed memory. Must track all outstanding work
   requests and only deregister MRs after all completions are drained.

2. **Pre-posted receive buffer exhaustion**: If the receiver runs out of
   posted RECV buffers, the sender's SEND will fail with RNR (Receiver
   Not Ready). Flow control must ensure RECV buffers are replenished
   promptly.

3. **QP error states**: A single bad work request can transition the QP
   to ERROR state, causing all subsequent operations to fail. Error
   recovery requires draining the CQ, destroying the QP, and creating a
   new one.

4. **Cross-platform testing**: RDMA requires InfiniBand or RoCE
   hardware. CI testing would need SoftRoCE (rxe) or a hardware-in-loop
   setup. Tests must be guarded with `Rdma.isAvailable()`.

5. **Native library distribution**: The native library links against
   libibverbs and librdmacm, which must be present on the target system.
   Consider static linking or documenting runtime dependencies.

---

## 7. Estimated File Count

| Module | Files | Description |
|--------|-------|-------------|
| transport-classes-rdma | ~30 Java + 4 native-image configs | All Java classes + resources |
| transport-native-rdma | ~4 C files + pom.xml | JNI native code |
| Total | ~38 files | |

---

## 8. Getting Started

The first concrete code change after this plan is Phase 1: creating the
two module directories with `pom.xml` files and registering them in the
parent POM. This can be done immediately and verified with `mvn
compile`.
