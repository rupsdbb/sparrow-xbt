# Sparrow XBT

**Sparrow, but it noticed the hardfork.**

Sparrow XBT is [Sparrow Wallet](https://github.com/sparrowwallet/sparrow) for Bitcoin since block 961640, where
proof of work moved to BLAKE2b (XBT). It keeps Sparrow's look, its detail and its workflow. Under the hood it reads
the new 164-byte block headers, checks BLAKE2b proof of work, and signs with the unified signature hash, so a spend
made here cannot be replayed on the chain that kept SHA256d.

> Not a Sparrow release. Neither affiliated with nor supported by the Sparrow project, so please send bugs
> [here](https://github.com/rupsdbb/sparrow-xbt/issues), not upstream.

## What's different from Sparrow

The app still calls itself Sparrow; its version carries the `-xbt` suffix (`2.5.7-xbt.1`). Underneath it is `sparrow-xbt`: data folder, package and launcher names, so it installs and runs next to an official Sparrow without touching it.

| | |
|---|---|
| **Block headers** | v2 (BLAKE2b) headers parsed and verified from the activation height, with the one-off target shift at 961640 |
| **Replay protection** | Signs with the unified sighash (`0x20` opt-in bit) once the chain has activated; each hardware keystore has a "device supports it" switch, and the send tab says whether a transaction is protected |
| **Coinbase maturity** | Honours the extended maturity (6480 blocks, and 25920 from 979919); the wallet shows immature coins and when they unlock |
| **Servers** | Electrum protocol up to 1.8, which XBT electrs requires. No public servers: point it at your own [electrs](https://github.com/rupsdbb/electrs) or Bitcoin Knots node |
| **Fiat prices** | Optional, from [xbt.live](https://xbt.live) (live rates in 19 currencies, USD history from Sep 2026). Sources quoting SHA256d BTC are switched off |
| **Data folder** | `~/.sparrow-xbt` (Windows: `%APPDATA%\Sparrow-xbt`), so it never touches a Sparrow install's wallets |

Everything else, including the transaction editor, multisig, PSBT and QR flows, and hardware wallets, is Sparrow's.

## Connecting

Sparrow XBT has no public servers. Under **Settings → Server**, choose:

- **Private Electrum** and enter your electrs, for example `tcp://electrs.home:50001` or `ssl://…:50002`. Use an
  electrs built for the BLAKE2b chain, such as [rupsdbb/electrs](https://github.com/rupsdbb/electrs); a stock electrs
  can't follow the chain past 961640.
- **Bitcoin Knots** for a direct RPC connection to a Knots node that has the BLAKE2b hardfork.

## Building

Requires JDK 25.

```sh
git clone https://github.com/rupsdbb/sparrow-xbt.git
cd sparrow-xbt
./gradlew jpackage
```

The app image is written to `build/jpackage/SparrowXBT`. To run from source, use `./sparrow`.
`drongo/` and `lark/` are included as plain folders, not submodules.

### Release builds

A release is built with `releasePackage`, which runs every test, then verifies the compiled-in header checkpoints and
the live chain from block 961632 across the fork to the tip, and only then packages:

```sh
CHECKPOINT_SERVERS=ssl://electrs.example:50002 ./gradlew releasePackage
./repackage.sh   # Linux: recompress the .deb from zstd to xz
```

`CHECKPOINT_SERVERS` takes a comma-separated list of Electrum servers for this chain; the build fails without one.
Test networks are checked too when `CHECKPOINT_SERVERS_TESTNET4` (and so on) is set.

## Credits

- [Sparrow Wallet](https://github.com/sparrowwallet/sparrow) by Craig Raw: the wallet itself. If you find it useful,
  consider [donating to Sparrow](https://sparrowwallet.com/donate).
- [Shrike](https://github.com/privkeyio/shrike) by privkeyio: the BLAKE2b consensus work (header v2, proof of work,
  unified sighash, coinbase maturity) in drongo, lark and the app. Sparrow XBT takes that work and leaves Shrike's
  restyling behind.
- [xbt.live](https://xbt.live): fiat prices.

Based on Sparrow 2.5.7 and Shrike 2.5.7-blake2b.2.

## License

Apache License 2.0, like Sparrow; see [LICENSE](LICENSE).
