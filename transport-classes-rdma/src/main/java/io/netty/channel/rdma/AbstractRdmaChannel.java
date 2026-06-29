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

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufAllocator;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.channel.AbstractChannel;
import io.netty.channel.Channel;
import io.netty.channel.ChannelConfig;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelMetadata;
import io.netty.channel.ChannelOption;
import io.netty.channel.ChannelOutboundBuffer;
import io.netty.channel.ChannelPromise;
import io.netty.channel.ConnectTimeoutException;
import io.netty.channel.EventLoop;
import io.netty.channel.IoEvent;
import io.netty.channel.IoEventLoop;
import io.netty.channel.IoRegistration;
import io.netty.channel.RecvByteBufAllocator;
import io.netty.channel.ServerChannel;
import io.netty.util.ReferenceCountUtil;
import io.netty.util.internal.StringUtil;
import io.netty.util.internal.logging.InternalLogger;
import io.netty.util.internal.logging.InternalLoggerFactory;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.channels.AlreadyConnectedException;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.ConnectionPendingException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

abstract class AbstractRdmaChannel extends AbstractChannel {
    private static final InternalLogger logger = InternalLoggerFactory.getInstance(AbstractRdmaChannel.class);

    protected volatile boolean active;

    protected static final int READ_SCHEDULED = 1;
    protected static final int WRITE_SCHEDULED = 1 << 2;
    protected static final int CONNECT_SCHEDULED = 1 << 3;

    private short opsId = Short.MIN_VALUE;

    private long readId;
    private long writeId;
    private long connectId;

    protected byte ioState;

    protected boolean readPending;
    protected boolean inReadComplete;

    private ChannelPromise connectPromise;
    private ScheduledFuture<?> connectTimeoutFuture;
    private SocketAddress requestedRemoteAddress;

    private IoRegistration registration;

    private volatile SocketAddress local;
    private volatile SocketAddress remote;

    AbstractRdmaChannel(final Channel parent, boolean active) {
        super(parent);
        if (active) {
            this.active = true;
        }
    }

    final void autoReadCleared() {
        if (!isRegistered()) {
            return;
        }
        IoRegistration registration = this.registration;
        if (registration == null || !registration.isValid()) {
            return;
        }
        if (eventLoop().inEventLoop()) {
            clearRead();
        } else {
            eventLoop().execute(this::clearRead);
        }
    }

    private void clearRead() {
        assert eventLoop().inEventLoop();
        readPending = false;
        IoRegistration registration = this.registration;
        if (registration == null || !registration.isValid()) {
            return;
        }
        cancelOutstandingReads(registration);
    }

    protected final short nextOpsId() {
        short id = opsId++;
        if (id == 0) {
            id = opsId++;
        }
        return id;
    }

    @Override
    public boolean isOpen() {
        return active || registration != null;
    }

    @Override
    public boolean isActive() {
        return active;
    }

    @Override
    protected boolean isCompatible(final EventLoop loop) {
        return loop instanceof IoEventLoop && ((IoEventLoop) loop).isCompatible(AbstractRdmaUnsafe.class);
    }

    protected final ByteBuf newDirectBuffer(ByteBuf buf) {
        return newDirectBuffer(buf, buf);
    }

    protected final ByteBuf newDirectBuffer(Object holder, ByteBuf buf) {
        final int readableBytes = buf.readableBytes();
        if (readableBytes == 0) {
            ReferenceCountUtil.release(holder);
            return Unpooled.EMPTY_BUFFER;
        }

        final ByteBufAllocator alloc = alloc();
        if (alloc.isDirectBufferPooled()) {
            return newDirectBuffer0(holder, buf, alloc, readableBytes);
        }

        final ByteBuf directBuf = ByteBufUtil.threadLocalDirectBuffer();
        if (directBuf == null) {
            return newDirectBuffer0(holder, buf, alloc, readableBytes);
        }

        directBuf.writeBytes(buf, buf.readerIndex(), readableBytes);
        ReferenceCountUtil.safeRelease(holder);
        return directBuf;
    }

    private static ByteBuf newDirectBuffer0(Object holder, ByteBuf buf, ByteBufAllocator alloc, int capacity) {
        final ByteBuf directBuf = alloc.directBuffer(capacity);
        directBuf.writeBytes(buf, buf.readerIndex(), capacity);
        ReferenceCountUtil.safeRelease(holder);
        return directBuf;
    }

    protected abstract void cancelOutstandingReads(IoRegistration registration);

    protected abstract void cancelOutstandingWrites(IoRegistration registration);

    @Override
    protected void doDisconnect() throws Exception {
    }

    @Override
    protected void doClose() throws Exception {
        active = false;
        RdmaEndpoint endpoint = rdmaUnsafe().endpoint();
        if (endpoint != null) {
            endpoint.close();
        }
        if (registration != null) {
            registration.cancel();
        }
    }

    @Override
    protected final void doBeginRead() {
        if (readPending) {
            return;
        }
        readPending = true;
        if (inReadComplete || !isActive()) {
            return;
        }
        doBeginReadNow();
    }

    private void doBeginReadNow() {
        if ((ioState & READ_SCHEDULED) == 0) {
            rdmaUnsafe().scheduleRead();
        }
    }

    @Override
    protected void doWrite(ChannelOutboundBuffer in) {
        if ((ioState & WRITE_SCHEDULED) != 0) {
            return;
        }
        if (scheduleWrite(in) > 0) {
            ioState |= WRITE_SCHEDULED;
        }
    }

    private int scheduleWrite(ChannelOutboundBuffer in) {
        if (in == null || in.size() == 0) {
            return 0;
        }
        return rdmaUnsafe().scheduleWrite(in);
    }

    protected final IoRegistration registration() {
        assert registration != null;
        return registration;
    }

    private AbstractRdmaUnsafe rdmaUnsafe() {
        return (AbstractRdmaUnsafe) unsafe();
    }

    @Override
    protected void doRegister(ChannelPromise promise) {
        IoEventLoop eventLoop = (IoEventLoop) eventLoop();
        eventLoop.register(rdmaUnsafe()).addListener(f -> {
            if (f.isSuccess()) {
                registration = (IoRegistration) f.getNow();
                promise.setSuccess();
            } else {
                promise.setFailure(f.cause());
            }
        });
    }

    @Override
    protected final void doDeregister() {
        if (registration != null) {
            registration.cancel();
        }
    }

    @Override
    protected void doBind(final SocketAddress local) throws Exception {
        if (local instanceof InetSocketAddress) {
            checkResolvable((InetSocketAddress) local);
        }
        this.local = local;
    }

    protected static void checkResolvable(InetSocketAddress addr) {
        if (addr.isUnresolved()) {
            throw new java.nio.channels.UnresolvedAddressException();
        }
    }

    @Override
    protected final SocketAddress localAddress0() {
        return local;
    }

    @Override
    protected final SocketAddress remoteAddress0() {
        return remote;
    }

    @Override
    protected Object filterOutboundMessage(Object msg) {
        if (msg instanceof ByteBuf) {
            ByteBuf buf = (ByteBuf) msg;
            return buf.hasMemoryAddress() ? buf : newDirectBuffer(buf);
        }
        throw new UnsupportedOperationException("unsupported message type: " + StringUtil.simpleClassName(msg));
    }

    private void cancelConnectTimeoutFuture() {
        if (connectTimeoutFuture != null) {
            connectTimeoutFuture.cancel(false);
            connectTimeoutFuture = null;
        }
    }

    protected abstract class AbstractRdmaUnsafe extends AbstractUnsafe implements RdmaIoHandle {
        private RdmaRecvByteAllocatorHandle allocHandle;
        private RdmaEndpoint endpoint;

        /**
         * Schedule a read and returns the number of expected completions.
         *
         * @return the number of expected completions.
         */
        protected abstract int scheduleRead0();

        /**
         * Schedule a write from the outbound buffer and returns the number of expected completions.
         *
         * @param in the outbound buffer.
         * @return the number of expected completions.
         */
        protected abstract int scheduleWrite0(ChannelOutboundBuffer in);

        /**
         * Called once a read was completed.
         *
         * @param opcode   the WC opcode.
         * @param status   the WC status.
         * @param wrId     the work request ID.
         * @param byteLen  the number of bytes received.
         * @param immData  immediate data.
         */
        protected abstract void readComplete0(byte opcode, int status, long wrId, int byteLen, int immData);

        /**
         * Called once a write was completed.
         *
         * @param opcode the WC opcode.
         * @param status the WC status.
         * @param wrId   the work request ID.
         * @param byteLen the number of bytes sent.
         */
        protected abstract void writeComplete0(byte opcode, int status, long wrId, int byteLen);

        void scheduleRead() {
            if ((ioState & READ_SCHEDULED) == 0) {
                int num = scheduleRead0();
                if (num > 0) {
                    ioState |= READ_SCHEDULED;
                }
            }
        }

        int scheduleWrite(ChannelOutboundBuffer in) {
            int num = scheduleWrite0(in);
            if (num > 0) {
                ioState |= WRITE_SCHEDULED;
            }
            return num;
        }

        void setEndpoint(RdmaEndpoint endpoint) {
            this.endpoint = endpoint;
        }

        RdmaEndpoint endpoint() {
            return endpoint;
        }

        @Override
        public void handle(IoRegistration registration, IoEvent ioEvent) {
            RdmaIoEvent event = (RdmaIoEvent) ioEvent;
            byte op = event.opcode();
            int status = event.status();
            long wrId = event.wrId();
            int byteLen = event.byteLen();
            int immData = event.immData();

            if (op == Native.IBV_WC_SEND || op == Native.IBV_WC_RDMA_WRITE || op == Native.IBV_WC_RDMA_READ) {
                writeComplete0(op, status, wrId, byteLen);
            } else if (op == Native.IBV_WC_RECV || op == Native.IBV_WC_RECV_RDMA_WITH_IMM) {
                readComplete0(op, status, wrId, byteLen, immData);
            }

            if (ioState == 0 && !isActive()) {
                registration.cancel();
            }
        }

        @Override
        public void unregistered() {
        }

        @Override
        public void close() throws Exception {
            close(voidPromise());
        }

        @Override
        public void connect(
                final SocketAddress remoteAddress, final SocketAddress localAddress, final ChannelPromise promise) {
            if (promise.isDone() || !ensureOpen(promise)) {
                return;
            }

            try {
                if (connectPromise != null) {
                    throw new ConnectionPendingException();
                }
                if (remote != null) {
                    throw new AlreadyConnectedException();
                }
                if (remoteAddress instanceof InetSocketAddress) {
                    checkResolvable((InetSocketAddress) remoteAddress);
                }

                requestedRemoteAddress = remoteAddress;
                ioState |= CONNECT_SCHEDULED;

                // The actual connection (rdma_resolve_addr, rdma_connect) will be handled
                // by the IoHandler when it processes the registration.
            } catch (Throwable t) {
                closeIfClosed();
                promise.tryFailure(t);
                return;
            }
            connectPromise = promise;
            int connectTimeoutMillis = config().getConnectTimeoutMillis();
            if (connectTimeoutMillis > 0) {
                connectTimeoutFuture = eventLoop().schedule(new Runnable() {
                    @Override
                    public void run() {
                        ChannelPromise connectPromise = AbstractRdmaChannel.this.connectPromise;
                        if (connectPromise != null && !connectPromise.isDone() &&
                                connectPromise.tryFailure(new ConnectTimeoutException(
                                        "connection timed out: " + remoteAddress))) {
                            close(voidPromise());
                        }
                    }
                }, connectTimeoutMillis, TimeUnit.MILLISECONDS);
            }

            promise.addListener(new ChannelFutureListener() {
                @Override
                public void operationComplete(ChannelFuture future) {
                    if (future.isCancelled()) {
                        cancelConnectTimeoutFuture();
                        connectPromise = null;
                        close(voidPromise());
                    }
                }
            });
        }

        @Override
        public final RdmaRecvByteAllocatorHandle recvBufAllocHandle() {
            if (allocHandle == null) {
                allocHandle = new RdmaRecvByteAllocatorHandle(
                        (RecvByteBufAllocator.ExtendedHandle) config().getRecvByteBufAllocator().newHandle());
            }
            return allocHandle;
        }

        protected final void fulfillConnectPromise(ChannelPromise promise, boolean wasActive) {
            assert eventLoop().inEventLoop();
            cancelConnectTimeoutFuture();
            if (!promise.trySuccess()) {
                return;
            }
            active = true;
            if (wasActive != isActive()) {
                pipeline().fireChannelActive();
            }
            if (readPending) {
                doBeginReadNow();
            }
        }
    }
}
