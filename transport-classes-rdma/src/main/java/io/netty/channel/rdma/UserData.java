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

/**
 * Packs (registrationId, opcode, data) into a 64-bit long that serves as the
 * work request ID (wr_id) for RDMA work completions.
 *
 * Layout:
 * <pre>
 *  63             32 31      24 23      16 15       0
 * [     id        ][ unused ][   op    ][   data    ]
 * </pre>
 */
final class UserData {
    private UserData() {
    }

    static long encode(int id, byte op, short data) {
        return ((long) id << Integer.SIZE) | ((op & 0xFFL) << Short.SIZE) | (data & 0xFFFFL);
    }

    static int decodeId(long udata) {
        return (int) (udata >>> Integer.SIZE);
    }

    static byte decodeOp(long udata) {
        return (byte) (udata >>> Short.SIZE);
    }

    static short decodeData(long udata) {
        return (short) udata;
    }
}
