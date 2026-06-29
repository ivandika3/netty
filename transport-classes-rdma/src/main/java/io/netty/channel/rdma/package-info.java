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
/**
 * RDMA (Remote Direct Memory Access) transport for Netty, implemented via
 * <a href="https://github.com/linux-rdma/rdma-core">libibverbs</a> and
 * <a href="https://github.com/linux-rdma/rdma-core">librdmacm</a>.
 * This optional native transport requires Linux with RDMA hardware
 * (InfiniBand or RoCE) and Java 9 or newer.
 */
package io.netty.channel.rdma;
