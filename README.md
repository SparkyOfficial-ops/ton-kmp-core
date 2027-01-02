# ton-kmp-core

[![Maven Central](https://img.shields.io/maven-central/v/io.github.sparkyofficial-ops/ton-core)](https://central.sonatype.com/artifact/io.github.sparkyofficial-ops/ton-core)
[![CI](https://github.com/SparkyOfficial-ops/ton-kmp-core/actions/workflows/ci.yml/badge.svg)](https://github.com/SparkyOfficial-ops/ton-kmp-core/actions/workflows/ci.yml)
[![codecov](https://codecov.io/gh/SparkyOfficial-ops/ton-kmp-core/graph/badge.svg)](https://codecov.io/gh/SparkyOfficial-ops/ton-kmp-core)
[![Release](https://img.shields.io/github/v/release/SparkyOfficial-ops/ton-kmp-core)](https://github.com/SparkyOfficial-ops/ton-kmp-core/releases)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Buy Me a Coffee](https://img.shields.io/badge/Buy%20Me%20a%20Coffee-sparkyofficial-FFDD00?logo=buy-me-a-coffee&logoColor=black)](https://buymeacoffee.com/sparkyofficial)

Lightweight Kotlin Multiplatform SDK for The Open Network (TON) targeting JVM 11+ and Android (minSdk 24).

## Modules

| Module | Artifact | Contents |
| :--- | :--- | :--- |
| `ton-core` | `io.github.sparkyofficial-ops:ton-core:0.1.0` | `Address`, 128-bit `Coins`, `BitString`, `Cell`, `CellBuilder`, `CellSlice`, single-root `Boc` with optional CRC32C, snake cells, `WalletStateInit` (`v2r1` to `v5r1`) |
| `ton-crypto` | `io.github.sparkyofficial-ops:ton-crypto:0.1.0` | Ed25519 keypairs and signatures, HMAC-SHA512, PBKDF2-HMAC-SHA512, 24-word TON `Mnemonic`, TonConnect `TonProof` verifier |
| `ton-contracts` | `io.github.sparkyofficial-ops:ton-contracts:0.1.0` | `WalletV4R2` (stateInit, address derivation, up to 4 messages), `WalletW5` (`v5r1`, up to 255 messages), TEP-74 `Jetton` transfer and burn payloads |
| `ton-client` | `io.github.sparkyofficial-ops:ton-client:0.1.0` | Ktor HTTP clients for TON Center API v2 (`TonClient`) and v3 (`TonCenterV3Client`), plus configurable `RetryPolicy` for `429` and transient errors |

## Installation

Add the modules you need from Maven Central:

```kotlin
dependencies {
    implementation("io.github.sparkyofficial-ops:ton-core:0.1.0")
    implementation("io.github.sparkyofficial-ops:ton-crypto:0.1.0")
    implementation("io.github.sparkyofficial-ops:ton-contracts:0.1.0")
    implementation("io.github.sparkyofficial-ops:ton-client:0.1.0")
}
```

## Usage

### Addresses, coins, cells, and BoC

```kotlin
import ton.core.Address
import ton.core.Boc
import ton.core.Cell
import ton.core.Coins
import ton.core.toBocBase64

val address = Address.parse("EQCD39VS5jcptHL8vMjEXrzGaRcCVYto7HUn4bpAOg8xqB2N")
val amount = Coins.ofTon("1.5") + Coins.ofNano(250_000_000L) // 1.75 TON

val cell = Cell.build {
    storeUint(0L, 32)
    storeAddress(address)
    storeCoins(amount)
    storeSnakeString("Invoice #42")
}

val bocBase64 = cell.toBocBase64(hasCrc32c = true)
val restored = Boc.fromBase64(bocBase64)
```

### Wallet W5 (v5r1) transfer with Jetton payload

```kotlin
import ton.client.TonClient
import ton.contracts.W5Action
import ton.contracts.WalletW5
import ton.contracts.buildJettonTransferPayload
import ton.contracts.buildTextCommentCell
import ton.core.Address
import ton.core.Coins
import ton.core.toBocBase64
import ton.crypto.Mnemonic

val words = Mnemonic.generate()
val keyPair = Mnemonic.toKeyPair(words)
val wallet = WalletW5.fromPublicKey(
    publicKey = keyPair.publicKey,
    networkGlobalId = WalletW5.TESTNET_GLOBAL_ID
)

val jettonPayload = buildJettonTransferPayload(
    amount = Coins.ofNano(1_000_000L),
    destination = Address.parse("EQCD39VS5jcptHL8vMjEXrzGaRcCVYto7HUn4bpAOg8xqB2N"),
    responseDestination = wallet.address,
    forwardTonAmount = Coins.ofNano(1L),
    forwardPayload = buildTextCommentCell("Order #1024")
)

val externalMessage = wallet.buildExternalMessage(
    keyPair = keyPair,
    seqno = 0L,
    validUntil = (System.currentTimeMillis() / 1000) + 60,
    actions = listOf(
        W5Action(
            destination = Address.parse("EQCD39VS5jcptHL8vMjEXrzGaRcCVYto7HUn4bpAOg8xqB2N"),
            amount = Coins.ofTon("0.05"),
            body = jettonPayload
        )
    )
)

TonClient.testnet(apiKey = "your-toncenter-key").use { client ->
    val info = client.getAddressInformation(wallet.address)
    println("Balance: ${info.balance}, state: ${info.state}")
    client.sendBoc(externalMessage.toBocBase64())
}
```

### Wallet v4r2 multi-message transfer

```kotlin
import ton.contracts.WalletMessage
import ton.contracts.WalletV4R2
import ton.contracts.buildTextCommentCell
import ton.core.Address
import ton.core.Coins
import ton.crypto.Ed25519

val keyPair = Ed25519.generateKeyPair()
val wallet = WalletV4R2.fromPublicKey(keyPair.publicKey)
val recipient = Address.parse("EQCD39VS5jcptHL8vMjEXrzGaRcCVYto7HUn4bpAOg8xqB2N")

val extMessage = wallet.createTransfer(
    keyPair = keyPair,
    seqno = 0L,
    validUntil = (System.currentTimeMillis() / 1000) + 60,
    messages = listOf(
        WalletMessage(destination = recipient, amount = Coins.ofTon("0.1"), body = buildTextCommentCell("First")),
        WalletMessage(destination = recipient, amount = Coins.ofTon("0.2"), body = buildTextCommentCell("Second"))
    )
)
```

### TON Center API v3 with retry policy

```kotlin
import ton.client.RetryPolicy
import ton.client.TonCenterV3Client
import ton.core.Address

val address = Address.parse("0QCqFrX1DL5i1EVSvFaINW8ky9znid3UeTiuZADs4p1gKp-l")

TonCenterV3Client.testnet(
    apiKey = "your-toncenter-key",
    retryPolicy = RetryPolicy(maxRetries = 3, initialDelayMillis = 500L)
).use { client ->
    val wallets = client.walletStates(listOf(address))
    val seqno = wallets.wallets.single().seqno
    val txs = client.transactions(account = address, limit = 5)
    println("seqno=$seqno, recent txs=${txs.transactions.size}")
}
```

### TonConnect `ton_proof` verification

```kotlin
import ton.core.Address
import ton.crypto.TonProof
import ton.crypto.TonProofDomain
import ton.crypto.TonProofPayload
import ton.crypto.TonProofVerificationResult

val proof = TonProofPayload(
    address = Address.parse("0QCqFrX1DL5i1EVSvFaINW8ky9znid3UeTiuZADs4p1gKp-l"),
    timestamp = 1_798_905_000L,
    domain = TonProofDomain("dapp.example.com"),
    payload = "server-issued-nonce",
    signatureBase64 = "<base64-ed25519-signature>",
    stateInitBase64 = "<base64-wallet-state-init-boc>"
)

when (val result = TonProof.verify(
    proof = proof,
    expectedDomain = "dapp.example.com",
    expectedPayload = "server-issued-nonce",
    nowEpochSeconds = System.currentTimeMillis() / 1000L,
    requireStateInit = true
)) {
    is TonProofVerificationResult.Valid -> println("Verified ${result.walletVersion} wallet ${result.address}")
    is TonProofVerificationResult.Invalid -> println("Rejected: ${result.reason} (${result.detail})")
}
```

## Build and test

```bash
./gradlew check
```

The Android target is enabled automatically when `ANDROID_HOME`, `ANDROID_SDK_ROOT`, or `local.properties` (`sdk.dir=...`) is configured. On JVM-only hosts, `./gradlew check` compiles and runs the JVM target and unit tests.

## Roadmap

### v0.1.0: Clean working core (current milestone)
- [x] `ton-core`: `Address` (`parseOrNull`, `isValid`, testnet flag), 128-bit `Coins`, `BitString`, `Cell`, `Boc` (with CRC32C and snake cells for long comments)
- [x] `ton-crypto`: `Ed25519`, `KeyPair`, `Mnemonic` (parse, validate, seed derivation, generation)
- [x] `ton-contracts`: `WalletV4R2` (with `stateInit` and up to 4 messages), `WalletW5` (`v5r1`, up to 255 messages), TEP-74 `Jetton` transfer and burn builders
- [x] `ton-client`: TON Center v2 Ktor client (`mainnet`/`testnet`, safe client ownership, `429` retry metadata, `MockEngine` tests)
- [x] GitHub Actions CI, MIT `LICENSE`, and unit test suite for all modules
- [x] Publish to Maven Central under `io.github.sparkyofficial-ops` (JVM 11+ and Android)

### v0.2.0: TON Center v3, TonConnect proof, and ecosystem reuse
- [x] `ton-client`: TON Center API v3 client (`accountStates`, `walletStates`, `transactions`, `blocks`, `runGetMethod`, `estimateFee`, `message`)
- [x] `ton-client`: Configurable retry and backoff middleware for HTTP `429` and transient errors
- [x] `ton-core` and `ton-crypto`: `ton_proof` verification and `WalletStateInit` (`v2r1` to `v5r1`) key binding helpers
- [ ] `ton-contracts`: TEP-62 NFT transfer builder and payload decoder (text, jetton, nft)
- [ ] Reuse `ton-kmp-core` from `kton-sdk` and `highload-v3-guard`

### v0.3.0: Indexer and backend helpers
- [ ] `ton-client`: TonAPI v2 Ktor client (`traces/emulate`, account events, webhook helpers)
- [ ] Payment watcher helper for matching incoming TON and Jetton transfers by memo with deduplication hooks
- [ ] `ton-core`: Multi-root BoC and exotic cell reading (`MerkleProof`, `PrunedBranch`)
- [ ] Optional `ton-ktor` extension module for TonConnect `ton_proof` authentication routes on Ktor Server

### v1.0.0: Stable
- [ ] Frozen public API with SemVer and Binary Compatibility Validator (`apiCheck`)
- [ ] Complete KDoc reference and runnable examples
- [ ] Full testnet end-to-end suite verified against `tonnector-rs`

### Post-1.0: Additional targets
- [ ] Native Apple / iOS (`iosArm64`, `iosSimulatorArm64`) crypto implementation
- [ ] JS and Wasm target evaluation

## Support

If `ton-kmp-core` saves you time, you can support development on [Buy Me a Coffee](https://buymeacoffee.com/sparkyofficial).

## License

MIT License. See [LICENSE](LICENSE).
