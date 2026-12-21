package com.apiclient.security;

import java.io.IOException;

public interface SecretStore {

    void put(String key, String secret) throws IOException;

    String get(String key) throws IOException;

    void delete(String key) throws IOException;

    String backendName();

    boolean isOsBacked();
}