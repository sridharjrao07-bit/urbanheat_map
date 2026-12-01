package com.uhims.model;

public record User(long id, String username, String role, String passwordHash) {}
