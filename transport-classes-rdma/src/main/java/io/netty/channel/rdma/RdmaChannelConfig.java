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

import io.netty.buffer.ByteBufAllocator;
import io.netty.channel.ChannelException;
import io.netty.channel.ChannelOption;
import io.netty.channel.DefaultChannelConfig;
import io.netty.channel.MessageSizeEstimator;
import io.netty.channel.RecvByteBufAllocator;
import io.netty.channel.WriteBufferWaterMark;

import java.util.Map;

abstract class RdmaChannelConfig extends DefaultChannelConfig {

    private volatile int maxRecvWr = 256;
    private volatile int maxSendWr = 256;
    private volatile int maxSendSge = 4;
    private volatile int maxRecvSge = 4;
    private volatile int maxInlineData = 64;
    private volatile int mrPoolSize = 1024 * 1024;
    private volatile int accessFlags = Native.IBV_ACCESS_LOCAL_WRITE |
            Native.IBV_ACCESS_REMOTE_WRITE | Native.IBV_ACCESS_REMOTE_READ;
    private volatile boolean useRdmaWrite;

    RdmaChannelConfig(AbstractRdmaChannel channel) {
        super(channel);
    }

    RdmaChannelConfig(AbstractRdmaChannel channel, RecvByteBufAllocator allocator) {
        super(channel, allocator);
    }

    @Override
    public Map<ChannelOption<?>, Object> getOptions() {
        return getOptions(super.getOptions(),
                RdmaChannelOption.RDMA_MAX_RECV_WR, RdmaChannelOption.RDMA_MAX_SEND_WR,
                RdmaChannelOption.RDMA_MAX_SEND_SGE, RdmaChannelOption.RDMA_MAX_RECV_SGE,
                RdmaChannelOption.RDMA_MAX_INLINE_DATA, RdmaChannelOption.RDMA_MR_POOL_SIZE,
                RdmaChannelOption.RDMA_ACCESS_FLAGS, RdmaChannelOption.RDMA_USE_RDMA_WRITE);
    }

    @SuppressWarnings("unchecked")
    @Override
    public <T> T getOption(ChannelOption<T> option) {
        if (option == RdmaChannelOption.RDMA_MAX_RECV_WR) {
            return (T) Integer.valueOf(getMaxRecvWr());
        }
        if (option == RdmaChannelOption.RDMA_MAX_SEND_WR) {
            return (T) Integer.valueOf(getMaxSendWr());
        }
        if (option == RdmaChannelOption.RDMA_MAX_SEND_SGE) {
            return (T) Integer.valueOf(getMaxSendSge());
        }
        if (option == RdmaChannelOption.RDMA_MAX_RECV_SGE) {
            return (T) Integer.valueOf(getMaxRecvSge());
        }
        if (option == RdmaChannelOption.RDMA_MAX_INLINE_DATA) {
            return (T) Integer.valueOf(getMaxInlineData());
        }
        if (option == RdmaChannelOption.RDMA_MR_POOL_SIZE) {
            return (T) Integer.valueOf(getMrPoolSize());
        }
        if (option == RdmaChannelOption.RDMA_ACCESS_FLAGS) {
            return (T) Integer.valueOf(getAccessFlags());
        }
        if (option == RdmaChannelOption.RDMA_USE_RDMA_WRITE) {
            return (T) Boolean.valueOf(isUseRdmaWrite());
        }
        return super.getOption(option);
    }

    @Override
    public <T> boolean setOption(ChannelOption<T> option, T value) {
        validate(option, value);
        if (option == RdmaChannelOption.RDMA_MAX_RECV_WR) {
            setMaxRecvWr((Integer) value);
        } else if (option == RdmaChannelOption.RDMA_MAX_SEND_WR) {
            setMaxSendWr((Integer) value);
        } else if (option == RdmaChannelOption.RDMA_MAX_SEND_SGE) {
            setMaxSendSge((Integer) value);
        } else if (option == RdmaChannelOption.RDMA_MAX_RECV_SGE) {
            setMaxRecvSge((Integer) value);
        } else if (option == RdmaChannelOption.RDMA_MAX_INLINE_DATA) {
            setMaxInlineData((Integer) value);
        } else if (option == RdmaChannelOption.RDMA_MR_POOL_SIZE) {
            setMrPoolSize((Integer) value);
        } else if (option == RdmaChannelOption.RDMA_ACCESS_FLAGS) {
            setAccessFlags((Integer) value);
        } else if (option == RdmaChannelOption.RDMA_USE_RDMA_WRITE) {
            setUseRdmaWrite((Boolean) value);
        } else {
            return super.setOption(option, value);
        }
        return true;
    }

    int getMaxRecvWr() {
        return maxRecvWr;
    }

    void setMaxRecvWr(int maxRecvWr) {
        this.maxRecvWr = maxRecvWr;
    }

    int getMaxSendWr() {
        return maxSendWr;
    }

    void setMaxSendWr(int maxSendWr) {
        this.maxSendWr = maxSendWr;
    }

    int getMaxSendSge() {
        return maxSendSge;
    }

    void setMaxSendSge(int maxSendSge) {
        this.maxSendSge = maxSendSge;
    }

    int getMaxRecvSge() {
        return maxRecvSge;
    }

    void setMaxRecvSge(int maxRecvSge) {
        this.maxRecvSge = maxRecvSge;
    }

    int getMaxInlineData() {
        return maxInlineData;
    }

    void setMaxInlineData(int maxInlineData) {
        this.maxInlineData = maxInlineData;
    }

    int getMrPoolSize() {
        return mrPoolSize;
    }

    void setMrPoolSize(int mrPoolSize) {
        this.mrPoolSize = mrPoolSize;
    }

    int getAccessFlags() {
        return accessFlags;
    }

    void setAccessFlags(int accessFlags) {
        this.accessFlags = accessFlags;
    }

    boolean isUseRdmaWrite() {
        return useRdmaWrite;
    }

    void setUseRdmaWrite(boolean useRdmaWrite) {
        this.useRdmaWrite = useRdmaWrite;
    }

    @Override
    public RdmaChannelConfig setMaxMessagesPerRead(int maxMessagesPerRead) {
        super.setMaxMessagesPerRead(maxMessagesPerRead);
        return this;
    }

    @Override
    public RdmaChannelConfig setConnectTimeoutMillis(int connectTimeoutMillis) {
        super.setConnectTimeoutMillis(connectTimeoutMillis);
        return this;
    }

    @Override
    public RdmaChannelConfig setWriteSpinCount(int writeSpinCount) {
        super.setWriteSpinCount(writeSpinCount);
        return this;
    }

    @Override
    public RdmaChannelConfig setAllocator(ByteBufAllocator allocator) {
        super.setAllocator(allocator);
        return this;
    }

    @Override
    public RdmaChannelConfig setRecvByteBufAllocator(RecvByteBufAllocator allocator) {
        super.setRecvByteBufAllocator(allocator);
        return this;
    }

    @Override
    public RdmaChannelConfig setAutoRead(boolean autoRead) {
        super.setAutoRead(autoRead);
        return this;
    }

    @Override
    public RdmaChannelConfig setAutoClose(boolean autoClose) {
        super.setAutoClose(autoClose);
        return this;
    }

    @Override
    public RdmaChannelConfig setWriteBufferWaterMark(WriteBufferWaterMark writeBufferWaterMark) {
        super.setWriteBufferWaterMark(writeBufferWaterMark);
        return this;
    }

    @Override
    public RdmaChannelConfig setMessageSizeEstimator(MessageSizeEstimator estimator) {
        super.setMessageSizeEstimator(estimator);
        return this;
    }

    @Override
    protected void autoReadCleared() {
        ((AbstractRdmaChannel) channel).autoReadCleared();
    }
}
