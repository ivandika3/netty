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
import io.netty.channel.Channel;
import io.netty.channel.ChannelMetadata;
import io.netty.channel.ChannelOutboundBuffer;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.EventLoop;
import io.netty.channel.ChannelPromise;
import io.netty.channel.IoRegistration;
import io.netty.channel.socket.DuplexChannel;
import io.netty.channel.unix.Buffer;
import io.netty.util.internal.CleanableDirectBuffer;
import io.netty.util.internal.logging.InternalLogger;
import io.netty.util.internal.logging.InternalLoggerFactory;

import java.nio.ByteBuffer;

abstract class AbstractRdmaStreamChannel extends AbstractRdmaChannel implements DuplexChannel {
    private static final InternalLogger logger = InternalLoggerFactory.getInstance(AbstractRdmaStreamChannel.class);
    private static final ChannelMetadata METADATA = new ChannelMetadata(false, 16);

    private static final int RECV_BUF_SIZE = 4096;

    AbstractRdmaStreamChannel(Channel parent, boolean active) {
        super(parent, active);
    }

    @Override
    public ChannelMetadata metadata() {
        return METADATA;
    }

    @Override
    protected AbstractRdmaUnsafe newUnsafe() {
        return new RdmaStreamUnsafe();
    }

    @Override
    protected final void cancelOutstandingReads(IoRegistration registration) {
        // For RDMA, reads are posted RECV WRs; there is no direct cancel.
        // The QP will be destroyed on close which flushes all pending WRs.
    }

    @Override
    protected final void cancelOutstandingWrites(IoRegistration registration) {
        // Same as reads: QP destruction handles cleanup.
    }

    @Override
    public final ChannelFuture shutdown() {
        return shutdown(newPromise());
    }

    @Override
    public final ChannelFuture shutdown(final ChannelPromise promise) {
        ChannelFuture shutdownOutputFuture = shutdownOutput();
        if (shutdownOutputFuture.isDone()) {
            shutdownOutputDone(shutdownOutputFuture, promise);
        } else {
            shutdownOutputFuture.addListener(new ChannelFutureListener() {
                @Override
                public void operationComplete(final ChannelFuture shutdownOutputFuture) throws Exception {
                    shutdownOutputDone(shutdownOutputFuture, promise);
                }
            });
        }
        return promise;
    }

    @Override
    protected final void doShutdownOutput() throws Exception {
        doClose();
    }

    private void shutdownInput0(final ChannelPromise promise) {
        try {
            doClose();
            promise.setSuccess();
        } catch (Throwable cause) {
            promise.setFailure(cause);
        }
    }

    @Override
    public final boolean isOutputShutdown() {
        return !isActive();
    }

    @Override
    public final boolean isInputShutdown() {
        return !isActive();
    }

    @Override
    public final boolean isShutdown() {
        return !isActive();
    }

    @Override
    public final ChannelFuture shutdownOutput() {
        return shutdownOutput(newPromise());
    }

    @Override
    public final ChannelFuture shutdownOutput(final ChannelPromise promise) {
        EventLoop loop = eventLoop();
        if (loop.inEventLoop()) {
            ((AbstractUnsafe) unsafe()).shutdownOutput(promise);
        } else {
            loop.execute(new Runnable() {
                @Override
                public void run() {
                    ((AbstractUnsafe) unsafe()).shutdownOutput(promise);
                }
            });
        }
        return promise;
    }

    @Override
    public final ChannelFuture shutdownInput() {
        return shutdownInput(newPromise());
    }

    @Override
    public final ChannelFuture shutdownInput(final ChannelPromise promise) {
        EventLoop loop = eventLoop();
        if (loop.inEventLoop()) {
            shutdownInput0(promise);
        } else {
            loop.execute(new Runnable() {
                @Override
                public void run() {
                    shutdownInput0(promise);
                }
            });
        }
        return promise;
    }

    private void shutdownOutputDone(final ChannelFuture shutdownOutputFuture, final ChannelPromise promise) {
        ChannelFuture shutdownInputFuture = shutdownInput();
        if (shutdownInputFuture.isDone()) {
            shutdownDone(shutdownOutputFuture, shutdownInputFuture, promise);
        } else {
            shutdownInputFuture.addListener(new ChannelFutureListener() {
                @Override
                public void operationComplete(ChannelFuture shutdownInputFuture) throws Exception {
                    shutdownDone(shutdownOutputFuture, shutdownInputFuture, promise);
                }
            });
        }
    }

    private static void shutdownDone(ChannelFuture shutdownOutputFuture,
                                     ChannelFuture shutdownInputFuture,
                                     ChannelPromise promise) {
        Throwable shutdownOutputCause = shutdownOutputFuture.cause();
        Throwable shutdownInputCause = shutdownInputFuture.cause();
        if (shutdownOutputCause != null) {
            if (shutdownInputCause != null) {
                logger.info("Exception suppressed because a previous exception occurred.",
                             shutdownInputCause);
            }
            promise.setFailure(shutdownOutputCause);
        } else if (shutdownInputCause != null) {
            promise.setFailure(shutdownInputCause);
        } else {
            promise.setSuccess();
        }
    }

    protected class RdmaStreamUnsafe extends AbstractRdmaUnsafe {

        private ByteBuf readBuffer;
        private long readWrId;
        private long writeWrId;
        private CleanableDirectBuffer recvSgeCleanable;
        private ByteBuffer recvSgeMemory;
        private long recvSgeAddr;
        private CleanableDirectBuffer sendSgeCleanable;
        private ByteBuffer sendSgeMemory;
        private long sendSgeAddr;

        @Override
        protected int scheduleRead0() {
            assert readBuffer == null;
            assert readWrId == 0;

            final RdmaRecvByteAllocatorHandle allocHandle = recvBufAllocHandle();
            ByteBuf byteBuf = allocHandle.allocate(alloc());
            try {
                RdmaEndpoint endpoint = endpoint();
                if (endpoint == null) {
                    return 0;
                }

                // Ensure we have a registered SGE for the receive buffer.
                long bufAddr = Rdma.memoryAddress(byteBuf) + byteBuf.writerIndex();
                int bufLen = byteBuf.writableBytes();
                ensureRecvSge(bufAddr, bufLen);

                short opsid = nextOpsId();
                readWrId = registration().submit(RdmaIoOps.newRecv(
                        endpoint.qpHandle(), 0, recvSgeAddr, 1));
                readBuffer = byteBuf;
                byteBuf = null;
                return 1;
            } finally {
                if (byteBuf != null) {
                    byteBuf.release();
                }
            }
        }

        @Override
        protected int scheduleWrite0(ChannelOutboundBuffer in) {
            assert writeWrId == 0;

            Object msg = in.current();
            if (!(msg instanceof ByteBuf)) {
                return 0;
            }
            ByteBuf buf = (ByteBuf) msg;
            RdmaEndpoint endpoint = endpoint();
            if (endpoint == null) {
                return 0;
            }

            long address = Rdma.memoryAddress(buf) + buf.readerIndex();
            int length = buf.readableBytes();

            ensureSendSge(address, length);

            int sendFlags = Native.IBV_SEND_SIGNALED;
            if (length <= ((RdmaChannelConfig) config()).getMaxInlineData()) {
                sendFlags |= Native.IBV_SEND_INLINE;
            }

            writeWrId = registration().submit(RdmaIoOps.newSend(
                    endpoint.qpHandle(), 0, sendSgeAddr, 1, sendFlags));
            return 1;
        }

        @Override
        protected void readComplete0(byte opcode, int status, long wrId, int byteLen, int immData) {
            readWrId = 0;
            ByteBuf byteBuf = readBuffer;
            readBuffer = null;

            final RdmaRecvByteAllocatorHandle allocHandle = recvBufAllocHandle();
            final ChannelPipeline pipeline = pipeline();

            if (status != Native.IBV_WC_SUCCESS) {
                if (byteBuf != null) {
                    byteBuf.release();
                }
                allocHandle.readComplete();
                pipeline.fireChannelReadComplete();
                if (status != Native.IBV_WC_WR_FLUSH_ERR) {
                    pipeline.fireExceptionCaught(new java.io.IOException(
                            "RDMA RECV failed with status " + status));
                }
                return;
            }

            try {
                if (byteLen > 0) {
                    byteBuf.writerIndex(byteBuf.writerIndex() + byteLen);
                    allocHandle.lastBytesRead(byteLen);
                    allocHandle.incMessagesRead(1);
                    pipeline.fireChannelRead(byteBuf);
                    byteBuf = null;
                } else {
                    allocHandle.lastBytesRead(-1);
                    if (byteBuf != null) {
                        byteBuf.release();
                        byteBuf = null;
                    }
                    close(voidPromise());
                    allocHandle.readComplete();
                    pipeline.fireChannelReadComplete();
                    return;
                }

                if (allocHandle.continueReading()) {
                    scheduleRead();
                } else {
                    allocHandle.readComplete();
                    pipeline.fireChannelReadComplete();
                }
            } catch (Throwable t) {
                if (byteBuf != null) {
                    byteBuf.release();
                }
                allocHandle.readComplete();
                pipeline.fireChannelReadComplete();
                pipeline.fireExceptionCaught(t);
            }
        }

        @Override
        protected void writeComplete0(byte opcode, int status, long wrId, int byteLen) {
            writeWrId = 0;
            ioState &= ~WRITE_SCHEDULED;

            ChannelOutboundBuffer channelOutboundBuffer = unsafe().outboundBuffer();
            if (status != Native.IBV_WC_SUCCESS) {
                if (status != Native.IBV_WC_WR_FLUSH_ERR) {
                    handleWriteError(new java.io.IOException(
                            "RDMA SEND failed with status " + status));
                }
                return;
            }
            channelOutboundBuffer.removeBytes(byteLen);

            if (channelOutboundBuffer.size() > 0) {
                scheduleWrite(channelOutboundBuffer);
            }
        }

        private void ensureRecvSge(long addr, int length) {
            if (recvSgeMemory == null) {
                recvSgeCleanable = Buffer.allocateDirectBufferWithNativeOrder(Native.SIZEOF_IBV_SGE);
                recvSgeMemory = recvSgeCleanable.buffer();
                recvSgeAddr = Buffer.memoryAddress(recvSgeMemory);
            }
            // ibv_sge: addr (8 bytes), length (4 bytes), lkey (4 bytes)
            recvSgeMemory.putLong(0, addr);
            recvSgeMemory.putInt(8, length);
            recvSgeMemory.putInt(12, endpoint() != null ? 0 : 0);
        }

        private void ensureSendSge(long addr, int length) {
            if (sendSgeMemory == null) {
                sendSgeCleanable = Buffer.allocateDirectBufferWithNativeOrder(Native.SIZEOF_IBV_SGE);
                sendSgeMemory = sendSgeCleanable.buffer();
                sendSgeAddr = Buffer.memoryAddress(sendSgeMemory);
            }
            sendSgeMemory.putLong(0, addr);
            sendSgeMemory.putInt(8, length);
            sendSgeMemory.putInt(12, 0);
        }

        @Override
        public void unregistered() {
            super.unregistered();
            if (readBuffer != null) {
                readBuffer.release();
                readBuffer = null;
            }
            if (recvSgeCleanable != null) {
                recvSgeCleanable.clean();
                recvSgeCleanable = null;
                recvSgeMemory = null;
            }
            if (sendSgeCleanable != null) {
                sendSgeCleanable.clean();
                sendSgeCleanable = null;
                sendSgeMemory = null;
            }
        }
    }
}
