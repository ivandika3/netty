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

import io.netty.channel.IoHandle;
import io.netty.channel.IoHandler;
import io.netty.channel.IoHandlerContext;
import io.netty.channel.IoHandlerFactory;
import io.netty.channel.IoOps;
import io.netty.channel.IoRegistration;
import io.netty.channel.unix.Buffer;
import io.netty.channel.unix.Errors;
import io.netty.channel.unix.FileDescriptor;
import io.netty.util.collection.IntObjectHashMap;
import io.netty.util.collection.IntObjectMap;
import io.netty.util.concurrent.ThreadAwareExecutor;
import io.netty.util.internal.CleanableDirectBuffer;
import io.netty.util.internal.ObjectUtil;
import io.netty.util.internal.StringUtil;
import io.netty.util.internal.logging.InternalLogger;
import io.netty.util.internal.logging.InternalLoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static java.util.Objects.requireNonNull;

/**
 * {@link IoHandler} implemented in terms of the Linux RDMA API
 * (libibverbs + librdmacm).
 *
 * <p>Each handler instance owns a completion channel and its associated
 * completion queue. Registered channels submit work requests via
 * {@link IoRegistration#submit(IoOps)} and completions are dispatched
 * through {@link IoHandle#handle(IoRegistration, io.netty.channel.IoEvent)}.</p>
 */
public final class RdmaIoHandler implements IoHandler {
    private static final InternalLogger logger = InternalLoggerFactory.getInstance(RdmaIoHandler.class);
    private static final int WAKEUP_CLOSED = 1 << 30;
    private static final long INVALID_ID = 0;
    private static final long EVENTFD_TOKEN = PendingOpMap.token(1);

    private final RdmaIoHandlerConfig config;
    private final ThreadAwareExecutor executor;

    // RDMA device context and protection domain (shared across all channels on this handler)
    private final long contextHandle;
    private final long pdHandle;
    private final long compChannelHandle;
    private final long cqHandle;

    // Registration table
    private final IntObjectMap<DefaultRdmaRegistration> registrations;
    private final PendingOpMap pendingOps;
    private int nextRegistrationId = 1;

    // Wakeup mechanism via eventfd
    private final FileDescriptor eventfd;
    private final CleanableDirectBuffer eventfdReadBufCleanable;
    private final ByteBuffer eventfdReadBuf;
    private final long eventfdReadBufAddress;
    private final AtomicBoolean eventfdAsyncNotify = new AtomicBoolean();
    private final AtomicInteger wakeupWriters = new AtomicInteger();

    // CQ polling buffer
    private final CleanableDirectBuffer wcArrayCleanable;
    private final ByteBuffer wcArrayMemory;
    private final long wcArrayAddress;
    private static final int MAX_WC_PER_POLL = 64;

    private volatile boolean shuttingDown;
    private boolean closeCompleted;

    RdmaIoHandler(ThreadAwareExecutor executor, RdmaIoHandlerConfig config) {
        Rdma.ensureAvailability();
        this.executor = requireNonNull(executor, "executor");
        this.config = ObjectUtil.checkNotNull(config, "config").verifyAndClone();

        // Open RDMA device and allocate resources
        String[] devices = Native.ibvGetDeviceList();
        if (devices == null || devices.length == 0) {
            throw new IllegalStateException("No RDMA devices available");
        }
        this.contextHandle = Native.ibvOpenDevice(devices[0]);
        if (contextHandle == 0) {
            throw new IllegalStateException("Failed to open RDMA device: " + devices[0]);
        }
        this.pdHandle = Native.ibvAllocPd(contextHandle);
        if (pdHandle == 0) {
            Native.ibvCloseDevice(contextHandle);
            throw new IllegalStateException("Failed to allocate protection domain");
        }
        this.compChannelHandle = Native.ibvCreateCompChannel(contextHandle);
        if (compChannelHandle == 0) {
            Native.ibvDeallocPd(pdHandle);
            Native.ibvCloseDevice(contextHandle);
            throw new IllegalStateException("Failed to create completion channel");
        }
        this.cqHandle = Native.ibvCreateCq(contextHandle, config.getCqSize(), compChannelHandle, 0);
        if (cqHandle == 0) {
            Native.ibvDestroyCompChannel(compChannelHandle);
            Native.ibvDeallocPd(pdHandle);
            Native.ibvCloseDevice(contextHandle);
            throw new IllegalStateException("Failed to create completion queue");
        }

        registrations = new IntObjectHashMap<>();
        pendingOps = new PendingOpMap(256);

        // eventfd for wakeup
        eventfd = Native.newBlockingEventFd();
        eventfdReadBufCleanable = Buffer.allocateDirectBufferWithNativeOrder(Long.BYTES);
        eventfdReadBuf = eventfdReadBufCleanable.buffer();
        eventfdReadBufAddress = Buffer.memoryAddress(eventfdReadBuf);

        // WC polling array
        int wcSize = Native.SIZEOF_IBV_WC;
        wcArrayCleanable = Buffer.allocateDirectBufferWithNativeOrder(wcSize * MAX_WC_PER_POLL);
        wcArrayMemory = wcArrayCleanable.buffer();
        wcArrayAddress = Buffer.memoryAddress(wcArrayMemory);
    }

    long pdHandle() {
        return pdHandle;
    }

    long contextHandle() {
        return contextHandle;
    }

    RdmaIoHandlerConfig config() {
        return config;
    }

    /**
     * Create a QP for a channel using this handler's PD and CQ.
     *
     * @return a new {@link RdmaEndpoint}.
     */
    RdmaEndpoint createEndpoint() {
        long qpHandle = Native.ibvCreateQp(pdHandle, Native.IBV_QPT_RC,
                config.getMaxSendWr(), config.getMaxRecvWr(),
                config.getMaxSendSge(), config.getMaxRecvSge(),
                config.getMaxInlineData(), cqHandle, cqHandle);
        if (qpHandle == 0) {
            throw new IllegalStateException("Failed to create QP");
        }
        // Query the QP number -- we use a convention where ibvCreateQp returns
        // the QP handle and the QP number is obtained through a separate call.
        // For simplicity, we encode the QP number in the lower 32 bits of the handle.
        int qpNum = (int) qpHandle;
        return new RdmaEndpoint(qpHandle, cqHandle, pdHandle, contextHandle, qpNum);
    }

    @Override
    public void initialize() {
        // Request CQ notifications
        Native.ibvReqNotifyCq(cqHandle, 0);
    }

    @Override
    public int run(IoHandlerContext context) {
        if (closeCompleted) {
            if (context.shouldReportActiveIoTime()) {
                context.reportActiveIoTime(0);
            }
            return 0;
        }

        int ioCompletions;
        if (context.shouldReportActiveIoTime()) {
            long startTime = System.nanoTime();
            ioCompletions = pollAndDispatch();
            context.reportActiveIoTime(System.nanoTime() - startTime);
        } else {
            ioCompletions = pollAndDispatch();
        }
        return ioCompletions;
    }

    private int pollAndDispatch() {
        int ioCompletions = 0;
        for (int i = 0; i < 128; i++) {
            int numWc = Native.ibvPollCq(cqHandle, wcArrayAddress, MAX_WC_PER_POLL);
            if (numWc <= 0) {
                break;
            }
            for (int j = 0; j < numWc; j++) {
                int offset = j * Native.SIZEOF_IBV_WC;
                long wrId = wcArrayMemory.getLong(offset + Native.IBV_WC_OFFSETOF_WR_ID);
                int status = wcArrayMemory.getInt(offset + Native.IBV_WC_OFFSETOF_STATUS);
                byte opcode = wcArrayMemory.get(offset + Native.IBV_WC_OFFSETOF_OPCODE);
                int byteLen = wcArrayMemory.getInt(offset + Native.IBV_WC_OFFSETOF_BYTE_LEN);
                int immData = wcArrayMemory.getInt(offset + Native.IBV_WC_OFFSETOF_IMM_DATA);
                int qpNum = wcArrayMemory.getInt(offset + Native.IBV_WC_OFFSETOF_QP_NUM);

                if (handleCompletion(status, opcode, wrId, byteLen, immData, qpNum)) {
                    ioCompletions++;
                }
            }
        }

        // Re-arm CQ notification
        if (ioCompletions > 0) {
            Native.ibvReqNotifyCq(cqHandle, 0);
        }
        return ioCompletions;
    }

    private boolean handleCompletion(int status, byte opcode, long wrId, int byteLen, int immData, int qpNum) {
        try {
            if (wrId == EVENTFD_TOKEN) {
                eventfdAsyncNotify.set(false);
                return false;
            }
            if (wrId >= 0) {
                // Fast path: decode from packed UserData
                int id = UserData.decodeId(wrId);
                byte op = UserData.decodeOp(wrId);
                short data = UserData.decodeData(wrId);
                DefaultRdmaRegistration registration = registrations.get(id);
                if (registration != null) {
                    registration.handle(status, opcode, wrId, byteLen, immData, qpNum);
                    return true;
                }
                if (logger.isDebugEnabled()) {
                    logger.debug("ignoring completion for unknown registration (id={}, op={}, wrId={})",
                            id, Native.opToStr(opcode), wrId);
                }
                return false;
            }
            // Slow path: lookup in PendingOpMap
            int slot = pendingOps.findSlot(wrId);
            if (slot != -1) {
                int registrationId = pendingOps.registrationId(slot);
                DefaultRdmaRegistration registration = registrations.get(registrationId);
                pendingOps.release(slot);
                if (registration != null) {
                    registration.handle(status, opcode, wrId, byteLen, immData, qpNum);
                    return true;
                }
            }
            if (logger.isDebugEnabled()) {
                logger.debug("ignoring slow-path completion (wrId={}, op={})", wrId, Native.opToStr(opcode));
            }
            return false;
        } catch (Throwable t) {
            logger.warn("Unexpected exception in RDMA completion handling.", t);
            return true;
        }
    }

    @Override
    public void prepareToDestroy() {
        shuttingDown = true;
        for (DefaultRdmaRegistration registration : new java.util.ArrayList<>(registrations.values())) {
            try {
                registration.close();
            } catch (Exception e) {
                logger.debug("Exception closing registration", e);
            }
        }
        Native.eventFdWrite(eventfd.intValue(), 1L);
    }

    @Override
    public void destroy() {
        if (closeCompleted) {
            return;
        }
        closeCompleted = true;

        closeWakeupGate();
        try {
            eventfd.close();
        } catch (IOException e) {
            logger.warn("Failed to close eventfd", e);
        }
        eventfdReadBufCleanable.clean();
        wcArrayCleanable.clean();

        Native.ibvDestroyCq(cqHandle);
        Native.ibvDestroyCompChannel(compChannelHandle);
        Native.ibvDeallocPd(pdHandle);
        Native.ibvCloseDevice(contextHandle);
    }

    @Override
    public IoRegistration register(IoHandle handle) throws Exception {
        RdmaIoHandle rdmaHandle = cast(handle);
        if (shuttingDown) {
            throw new IllegalStateException("RdmaIoHandler is shutting down");
        }
        int startId = nextRegistrationId;
        DefaultRdmaRegistration registration = new DefaultRdmaRegistration(executor, rdmaHandle);
        for (;;) {
            int id = nextRegistrationId();
            DefaultRdmaRegistration old = registrations.put(id, registration);
            if (old != null) {
                assert old.handle != registration.handle;
                registrations.put(id, old);
                if (nextRegistrationId == startId) {
                    throw new IllegalStateException("registration id space exhausted");
                }
            } else {
                registration.setId(id);
                rdmaHandle.registered();
                break;
            }
        }
        return registration;
    }

    private int nextRegistrationId() {
        int id = nextRegistrationId;
        nextRegistrationId = id == Integer.MAX_VALUE ? 1 : id + 1;
        return id;
    }

    @Override
    public void wakeup() {
        if (!executor.isExecutorThread(Thread.currentThread()) &&
            !eventfdAsyncNotify.getAndSet(true)) {
            int s;
            do {
                s = wakeupWriters.get();
                if ((s & WAKEUP_CLOSED) != 0) {
                    return;
                }
            } while (!wakeupWriters.compareAndSet(s, s + 1));
            try {
                Native.eventFdWrite(eventfd.intValue(), 1L);
            } finally {
                wakeupWriters.decrementAndGet();
            }
        }
    }

    private void closeWakeupGate() {
        int s;
        do {
            s = wakeupWriters.get();
        } while (!wakeupWriters.compareAndSet(s, s | WAKEUP_CLOSED));
        while ((wakeupWriters.get() & ~WAKEUP_CLOSED) != 0) {
            Thread.onSpinWait();
        }
    }

    @Override
    public boolean isCompatible(Class<? extends IoHandle> handleType) {
        return RdmaIoHandle.class.isAssignableFrom(handleType);
    }

    private static RdmaIoHandle cast(IoHandle handle) {
        if (handle instanceof RdmaIoHandle) {
            return (RdmaIoHandle) handle;
        }
        throw new IllegalArgumentException("IoHandle of type " + StringUtil.simpleClassName(handle) + " not supported");
    }

    /**
     * Create a new {@link IoHandlerFactory} that creates {@link RdmaIoHandler}s.
     *
     * @return factory.
     */
    public static IoHandlerFactory newFactory() {
        return newFactory(new RdmaIoHandlerConfig());
    }

    /**
     * Create a new {@link IoHandlerFactory} that creates {@link RdmaIoHandler}s
     * with the given configuration.
     *
     * @param config the RDMA handler configuration.
     * @return factory.
     */
    public static IoHandlerFactory newFactory(RdmaIoHandlerConfig config) {
        Rdma.ensureAvailability();
        final RdmaIoHandlerConfig copy = ObjectUtil.checkNotNull(config, "config").verifyAndClone();
        return eventLoop -> new RdmaIoHandler(eventLoop, copy);
    }

    private final class DefaultRdmaRegistration implements IoRegistration {
        private final AtomicBoolean canceled = new AtomicBoolean();
        private final ThreadAwareExecutor executor;
        private final RdmaIoEvent event = new RdmaIoEvent();
        final RdmaIoHandle handle;

        private boolean removeLater;
        private int outstandingCompletions;
        private int id;
        private short opsId = Short.MIN_VALUE;

        DefaultRdmaRegistration(ThreadAwareExecutor executor, RdmaIoHandle handle) {
            this.executor = executor;
            this.handle = handle;
        }

        void setId(int id) {
            this.id = id;
        }

        @Override
        public long submit(IoOps ops) {
            RdmaIoOps rdmaOps = (RdmaIoOps) ops;
            if (!isValid()) {
                return INVALID_ID;
            }

            short data = nextOpsId();
            long packedWrId = UserData.encode(id, rdmaOps.opcode(), data);

            if (executor.isExecutorThread(Thread.currentThread())) {
                submit0(rdmaOps, packedWrId);
            } else {
                final long wrId = packedWrId;
                executor.execute(() -> submit0(rdmaOps, wrId));
            }
            return packedWrId;
        }

        private short nextOpsId() {
            short id = opsId++;
            if (id == 0) {
                id = opsId++;
            }
            return id;
        }

        private void submit0(RdmaIoOps ops, long wrId) {
            int ret;
            if (ops.opcode() == 0xFF) {
                // RECV
                ret = Native.ibvPostRecv(ops.qpHandle(), wrId, ops.sgListAddr(), ops.numSge());
            } else {
                ret = Native.ibvPostSend(ops.qpHandle(), ops.opcode(), wrId,
                        ops.sgListAddr(), ops.numSge(), ops.remoteAddr(), ops.rkey(),
                        ops.sendFlags(), ops.immData());
            }
            if (ret != 0) {
                logger.warn("Failed to post RDMA work request (ret={}, op={})",
                        ret, Native.wrOpToStr(ops.opcode()));
                return;
            }
            outstandingCompletions++;
        }

        @SuppressWarnings("unchecked")
        @Override
        public <T> T attachment() {
            return (T) RdmaIoHandler.this;
        }

        @Override
        public boolean isValid() {
            return !canceled.get();
        }

        @Override
        public boolean cancel() {
            if (!canceled.compareAndSet(false, true)) {
                return false;
            }
            if (executor.isExecutorThread(Thread.currentThread())) {
                tryRemove();
            } else {
                executor.execute(this::tryRemove);
            }
            return true;
        }

        private void tryRemove() {
            if (outstandingCompletions > 0) {
                removeLater = true;
                return;
            }
            remove();
        }

        private void remove() {
            DefaultRdmaRegistration old = registrations.remove(id);
            assert old == this;
            handle.unregistered();
        }

        void close() {
            assert executor.isExecutorThread(Thread.currentThread());
            try {
                handle.close();
            } catch (Exception e) {
                logger.debug("Exception during closing " + handle, e);
            }
        }

        void handle(int status, byte opcode, long wrId, int byteLen, int immData, int qpNum) {
            event.update(status, opcode, wrId, byteLen, immData, qpNum);
            handle.handle(this, event);
            if (--outstandingCompletions == 0 && removeLater) {
                removeLater = false;
                remove();
            }
        }
    }
}
