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
import io.netty.channel.socket.ServerSocketChannel;
import io.netty.channel.socket.ServerSocketChannelConfig;

import java.net.InetSocketAddress;
import java.net.SocketAddress;

/**
 * Server-side RDMA socket channel that accepts incoming RDMA connections.
 */
public final class RdmaServerSocketChannel extends AbstractRdmaServerChannel implements ServerSocketChannel {
    private final RdmaServerSocketChannelConfig config;

    public RdmaServerSocketChannel() {
        super(false);
        this.config = new RdmaServerSocketChannelConfig(this);
    }

    @Override
    public ServerSocketChannelConfig config() {
        return config;
    }

    @Override
    Channel newChildChannel(RdmaEndpoint endpoint) throws Exception {
        RdmaSocketChannel channel = new RdmaSocketChannel(this, true);
        ((AbstractRdmaChannel.AbstractRdmaUnsafe) channel.unsafe()).setEndpoint(endpoint);
        return channel;
    }

    @Override
    public InetSocketAddress remoteAddress() {
        return (InetSocketAddress) super.remoteAddress();
    }

    @Override
    public InetSocketAddress localAddress() {
        return (InetSocketAddress) super.localAddress();
    }

    @Override
    public void doBind(SocketAddress localAddress) throws Exception {
        super.doBind(localAddress);
        active = true;
    }
}
