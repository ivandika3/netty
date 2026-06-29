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

import io.netty.channel.Channel;
import io.netty.channel.ChannelMetadata;
import io.netty.channel.ChannelOutboundBuffer;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.ChannelPromise;
import io.netty.channel.IoEvent;
import io.netty.channel.IoRegistration;
import io.netty.channel.ServerChannel;
import io.netty.util.internal.logging.InternalLogger;
import io.netty.util.internal.logging.InternalLoggerFactory;

import java.net.SocketAddress;

abstract class AbstractRdmaServerChannel extends AbstractRdmaChannel implements ServerChannel {
    private static final InternalLogger logger = InternalLoggerFactory.getInstance(AbstractRdmaServerChannel.class);
    private static final ChannelMetadata METADATA = new ChannelMetadata(false, 16);

    private long acceptId;

    AbstractRdmaServerChannel(boolean active) {
        super(null, active);
    }

    @Override
    public ChannelMetadata metadata() {
        return METADATA;
    }

    @Override
    protected AbstractRdmaUnsafe newUnsafe() {
        return new RdmaServerUnsafe();
    }

    @Override
    protected final void doWrite(ChannelOutboundBuffer in) {
        throw new UnsupportedOperationException();
    }

    @Override
    protected final void cancelOutstandingReads(IoRegistration registration) {
        acceptId = 0;
    }

    @Override
    protected final void cancelOutstandingWrites(IoRegistration registration) {
        // Server channel does not write.
    }

    abstract Channel newChildChannel(RdmaEndpoint endpoint) throws Exception;

    private final class RdmaServerUnsafe extends AbstractRdmaUnsafe {

        @Override
        protected int scheduleRead0() {
            // Accept is handled through CM events, not through ibv_poll_cq.
            // The RdmaIoHandler will dispatch CM CONNECT_REQUEST events which
            // trigger newChildChannel().
            acceptId = 1;
            return 1;
        }

        @Override
        protected int scheduleWrite0(ChannelOutboundBuffer in) {
            throw new UnsupportedOperationException();
        }

        @Override
        protected void readComplete0(byte opcode, int status, long wrId, int byteLen, int immData) {
            acceptId = 0;
        }

        @Override
        protected void writeComplete0(byte opcode, int status, long wrId, int byteLen) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void handle(IoRegistration registration, IoEvent ioEvent) {
            RdmaIoEvent event = (RdmaIoEvent) ioEvent;
            // For server channels, we handle CM events (CONNECT_REQUEST)
            // through a separate path. Work completions are for data channels.
        }

        @Override
        public void connect(SocketAddress remoteAddress, SocketAddress localAddress, ChannelPromise promise) {
            promise.setFailure(new UnsupportedOperationException());
        }
    }
}
