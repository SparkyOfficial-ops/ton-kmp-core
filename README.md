# ton-kmp-core

![version](https://img.shields.io/badge/version-0.0.4--alpha-orange)
![readiness](https://img.shields.io/badge/readiness-~52%25-yellow)
![KMP](https://img.shields.io/badge/KMP-conceptually-blueviolet)
![iOS](https://img.shields.io/badge/iOS-compiled%20once%20in%202025-lightgrey)

> **⚠️ Disclaimer: Use at your own despair.**
>
> Экспериментальный Kotlin Multiplatform SDK для TON, который умеет ровно то, что было нужно автору в конкретный вторник вечером, и демонстративно падает с `NotImplementedError("someday")` на всём остальном.

## Что вообще здесь есть

| Модуль | Готовность | Честное описание |
| :--- | :---: | :--- |
| `ton-core` | ~80% | Единственный модуль, за который не стыдно: `Address`, `Coins`, `BitString`, `Cell`, `CellBuilder`, `CellSlice`, базовый однорутовый `Boc`. |
| `ton-crypto` | ~50% | JVM/Android костыль на BouncyCastle, притворяющийся KMP. Ed25519 + парсер 24-словной мнемоники. На остальных таргетах — `TODO("No crypto on this target")`. |
| `ton-contracts` | ~35% | `WalletV4R2` (подпись внешнего трансфера), одна 40-строчная функция `buildJettonTransferPayload` (работает — не трогай) и призрак `WalletW5`. |
| `ton-client` | ~40% | 3 метода к TON HTTP API v2 (`getAddressInformation`, `sendBoc`, `runGetMethod`) на Ktor/OkHttp и слепая вера в аптайм toncenter.com. |
| `ios-stub` | 0% | Пустая папка с `README.md`: «Куплю Mac — допишу». |

## Подключение

Публикации в Maven Central нет и в ближайшее время не предвидится. Подключайте через Gradle `includeBuild`, Git submodule, JitPack или просто скопируйте нужные классы к себе в проект:

```kotlin
// settings.gradle.kts
includeBuild("../ton-kmp-core")
```

## Что реально работает

### Address, Coins, Cell и BoC (`ton-core`)

```kotlin
val addr = Address.parse("EQCD39VS5jcptHL8vMjEXrzGaRcCVYto7HUn4bpAOg8xqB2N")
val amount = Coins.ofTon("1.5") + Coins.ofNano(250_000_000L) // 1.75 TON

val cell = Cell.build {
    storeUint(0L, 32)
    storeAddress(addr)
    storeCoins(amount)
    storeStringTail("gm TON")
}

val bocBase64 = cell.toBocBase64()
val restored = Boc.fromBase64(bocBase64)
```

### WalletV4R2 + Jetton transfer + HTTP API v2

```kotlin
val keyPair = Mnemonic.toKeyPair("abandon abandon ... ") // 24 слова
val wallet = WalletV4R2(address = myWalletAddress)

val jettonPayload = buildJettonTransferPayload(
    amount = Coins.ofNano(1_000_000L),
    destination = recipientAddress,
    responseDestination = myWalletAddress,
    forwardTonAmount = Coins.ofNano(1L)
)

val extMessage = wallet.createTransfer(
    keyPair = keyPair,
    seqno = 12L,
    destination = myJettonWalletAddress,
    amount = Coins.ofTon("0.05"),
    validUntil = (System.currentTimeMillis() / 1000) + 60,
    body = jettonPayload
)

val client = TonClient(apiKey = "your-toncenter-key")
val info = client.getAddressInformation(myWalletAddress)
client.sendBoc(extMessage.toBocBase64())
```

## Сборка и тесты

```bash
./gradlew test
```

Внутри 12 юнит-тестов на те 3 `Cell`, которые автор когда-то скопировал из мейннета, плюс базовые проверки `Address`, `Coins`, Ed25519, мнемоники и `WalletV4R2`.

## TODO (место, где вы тихо закрываете вкладку)

- [ ] **Wallet W5 (`WalletW5`)** — почти готов *(на самом деле там `data class W5Action` и `throw NotImplementedError("someday")`)*.
- [ ] **iOS / Native / JS / Wasm таргеты** — в `build.gradle.kts` висит `// TODO: fix xcode on windows`, криптография падает с `TODO("No crypto on this target")`.
- [ ] **TL-B парсер / кодогенератор** — нет и не будет, считайте `slice.loadUint(32)` руками.
- [ ] **Exotic cells** (`PrunedBranch`, `MerkleProof`, `Library`, `MerkleUpdate`) — бросают `UnsupportedOperationException("Too exotic for me")`.
- [ ] **Мульти-рут BoC и хитрые индексы (`has_cache_bits`)** — `NotImplementedError("someday")`.
- [ ] **NFT, DNS, Highload Wallet, SBT** — не существуют.
- [ ] **ADNL / Liteserver / HTTP API v3** — только HTTP API v2 и только хардкор.
- [ ] **Ретраи и балансировка эндпоинтов** — если `toncenter.com` отдаёт `429 Too Many Requests`, это проблема вызывающего кода.
- [ ] **Поддержка `tuple` в `runGetMethod`** — сейчас парсятся только `num` и `cell`, на `tuple` клиент вежливо разводит руками (`NotImplementedError("someday")`).
- [ ] **Проверка порядка слов в мнемонике и шифрование ключей** — парсер проверяет только наличие слов в словаре и выводит сид «как есть»; паролей и KeyStore нет как класса.
- [ ] **Флаг `testnetOnly` в `Address`** — молча игнорируется.
- [ ] **Публикация в Maven Central** — когда-нибудь.
