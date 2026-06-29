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

import io.netty.util.internal.ObjectUtil;

/**
 * Configuration for an {@link RdmaIoHandler}, managing settings for the
 * completion queue, queue pair limits, and polling behavior.
 */
public final class RdmaIoHandlerConfig {

    private int cqSize = 1024;
    private int maxSendWr = 256;
    private int maxRecvWr = 256;
    private int maxSendSge = 4;
    private int maxRecvSge = 4;
    private int maxInlineData = 64;
    private boolean busyPoll;

    public RdmaIoHandlerConfig() {
    }

    private RdmaIoHandlerConfig(RdmaIoHandlerConfig config) {
        this.cqSize = config.cqSize;
        this.maxSendWr = config.maxSendWr;
        this.maxRecvWr = config.maxRecvWr;
        this.maxSendSge = config.maxSendSge;
        this.maxRecvSge = config.maxRecvSge;
        this.maxInlineData = config.maxInlineData;
        this.busyPoll = config.busyPoll;
    }

    /**
     * Returns the completion queue size.
     *
     * @return cq size.
     */
    public int getCqSize() {
        return cqSize;
    }

    /**
     * Set the completion queue size.
     *
     * @param cqSize the completion queue size.
     * @return reference to this, for fluent usage.
     */
    public RdmaIoHandlerConfig setCqSize(int cqSize) {
        this.cqSize = ObjectUtil.checkPositive(cqSize, "cqSize");
        return this;
    }

    /**
     * Returns the maximum number of send work requests per QP.
     *
     * @return max send WRs.
     */
    public int getMaxSendWr() {
        return maxSendWr;
    }

    /**
     * Set the maximum number of send work requests per QP.
     *
     * @param maxSendWr the maximum send WRs.
     * @return reference to this, for fluent usage.
     */
    public RdmaIoHandlerConfig setMaxSendWr(int maxSendWr) {
        this.maxSendWr = ObjectUtil.checkPositive(maxSendWr, "maxSendWr");
        return this;
    }

    /**
     * Returns the maximum number of receive work requests per QP.
     *
     * @return max recv WRs.
     */
    public int getMaxRecvWr() {
        return maxRecvWr;
    }

    /**
     * Set the maximum number of receive work requests per QP.
     *
     * @param maxRecvWr the maximum recv WRs.
     * @return reference to this, for fluent usage.
     */
    public RdmaIoHandlerConfig setMaxRecvWr(int maxRecvWr) {
        this.maxRecvWr = ObjectUtil.checkPositive(maxRecvWr, "maxRecvWr");
        return this;
    }

    /**
     * Returns the maximum number of SGE entries per send WR.
     *
     * @return max send SGE.
     */
    public int getMaxSendSge() {
        return maxSendSge;
    }

    /**
     * Set the maximum number of SGE entries per send WR.
     *
     * @param maxSendSge the maximum send SGE.
     * @return reference to this, for fluent usage.
     */
    public RdmaIoHandlerConfig setMaxSendSge(int maxSendSge) {
        this.maxSendSge = ObjectUtil.checkPositive(maxSendSge, "maxSendSge");
        return this;
    }

    /**
     * Returns the maximum number of SGE entries per recv WR.
     *
     * @return max recv SGE.
     */
    public int getMaxRecvSge() {
        return maxRecvSge;
    }

    /**
     * Set the maximum number of SGE entries per recv WR.
     *
     * @param maxRecvSge the maximum recv SGE.
     * @return reference to this, for fluent usage.
     */
    public RdmaIoHandlerConfig setMaxRecvSge(int maxRecvSge) {
        this.maxRecvSge = ObjectUtil.checkPositive(maxRecvSge, "maxRecvSge");
        return this;
    }

    /**
     * Returns the maximum inline data size for send operations.
     *
     * @return max inline data.
     */
    public int getMaxInlineData() {
        return maxInlineData;
    }

    /**
     * Set the maximum inline data size for send operations.
     *
     * @param maxInlineData the maximum inline data.
     * @return reference to this, for fluent usage.
     */
    public RdmaIoHandlerConfig setMaxInlineData(int maxInlineData) {
        this.maxInlineData = ObjectUtil.checkPositiveOrZero(maxInlineData, "maxInlineData");
        return this;
    }

    /**
     * Returns whether busy-polling is enabled.
     *
     * @return {@code true} if busy-polling is enabled.
     */
    public boolean isBusyPoll() {
        return busyPoll;
    }

    /**
     * Enable or disable busy-polling of the completion queue.
     *
     * @param busyPoll {@code true} to enable busy-polling.
     * @return reference to this, for fluent usage.
     */
    public RdmaIoHandlerConfig setBusyPoll(boolean busyPoll) {
        this.busyPoll = busyPoll;
        return this;
    }

    RdmaIoHandlerConfig verifyAndClone() {
        Rdma.ensureAvailability();
        return new RdmaIoHandlerConfig(this);
    }
}
