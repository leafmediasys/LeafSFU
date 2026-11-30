package com.app.leafsfu.router;

import org.springframework.stereotype.Component;

@Component
public class MediaRouterFactory {
    public MediaRouter createRouter() {
        return new MediaRouter();
    }
}
