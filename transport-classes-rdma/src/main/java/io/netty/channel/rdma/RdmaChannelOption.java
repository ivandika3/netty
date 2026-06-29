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

import io.netty.channel.ChannelOption;

/**
 * {@link ChannelOption}s specific to the RDMA transport.
 */
public final class RdmaChannelOption {

    private RdmaChannelOption() {
    }

    /**
     * Maximum number of outstanding receive work requests.
     */
    public static final ChannelOption<Integer> RDMA_MAX_RECV_WR =
            ChannelOption.valueOf("RDMA_MAX_RECV_WR");

    /**
     * Maximum number of outstanding send work requests.
     */
    public static final ChannelOption<Integer> RDMA_MAX_SEND_WR =
            ChannelOption.valueOf("RDMA_MAX_SEND_WR");

    /**
     * Maximum number of SGE entries per send work request.
     */
    public static final ChannelOption<Integer> RDMA_MAX_SEND_SGE =
            ChannelOption.valueOf("RDMA_MAX_SEND_SGE");

    /**
     * Maximum number of SGE entries per receive work request.
     */
    public static final ChannelOption<Integer> RDMA_MAX_RECV_SGE =
            ChannelOption.valueOf("RDMA_MAX_RECV_SGE");

    /**
     * Maximum inline data size for send operations.
     */
    public static final ChannelOption<Integer> RDMA_MAX_INLINE_DATA =
            ChannelOption.valueOf("RDMA_MAX_INLINE_DATA");

    /**
     * Size of the memory region pool (in bytes) for pre-registered buffers.
     */
    public static final ChannelOption<Integer> RDMA_MR_POOL_SIZE =
            ChannelOption.valueOf("RDMA_MR_POOL_SIZE");

    /**
     * Access flags for memory registration.
     */
    public static final ChannelOption<Integer> RDMA_ACCESS_FLAGS =
            ChannelOption.valueOf("RDMA_ACCESS_FLAGS");

    /**
     * Whether to use RDMA_WRITE for data transfer instead of SEND/RECV.
     */
    public static final ChannelOption<Boolean> RDMA_USE_RDMA_WRITE =
            ChannelOption.valueOf("RDMA_USE_RDMA_WRITE");
}
