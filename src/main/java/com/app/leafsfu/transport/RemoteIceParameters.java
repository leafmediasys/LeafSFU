package com.app.leafsfu.transport;

import java.net.InetSocketAddress;
import java.util.List;

public record RemoteIceParameters(
        String usernameFragment,
        String password,
        List<InetSocketAddress> candidates) {
}
