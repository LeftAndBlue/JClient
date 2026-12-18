package com.jmgo.jellylite.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// DESIGN §3.2-A 认证与基础信息 DTO

@Serializable
data class PublicSystemInfo(
    @SerialName("Id") val id: String,
    @SerialName("ServerName") val serverName: String? = null,
    @SerialName("Version") val version: String? = null
)

@Serializable
data class AuthenticateByNameRequest(
    @SerialName("Username") val username: String,
    @SerialName("Pw") val pw: String
)

@Serializable
data class QuickConnectAuthRequest(
    @SerialName("Secret") val secret: String
)

@Serializable
data class UserDto(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String? = null,
    @SerialName("PrimaryImageTag") val primaryImageTag: String? = null
)

@Serializable
data class AuthenticationResult(
    @SerialName("User") val user: UserDto? = null,
    @SerialName("AccessToken") val accessToken: String? = null,
    @SerialName("ServerId") val serverId: String? = null
)

@Serializable
data class QuickConnectResult(
    @SerialName("Secret") val secret: String? = null,
    @SerialName("Code") val code: String? = null,
    @SerialName("Authenticated") val authenticated: Boolean? = null
)
