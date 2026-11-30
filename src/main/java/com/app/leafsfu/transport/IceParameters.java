package com.app.leafsfu.transport;

import java.util.List;

public record IceParameters(
        String usernameFragment,
        String password,
        List<IceCandidateInfo> candidates) {
}
