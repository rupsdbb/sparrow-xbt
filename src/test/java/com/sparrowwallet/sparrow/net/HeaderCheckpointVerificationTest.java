package com.sparrowwallet.sparrow.net;

import com.sparrowwallet.drongo.Network;
import com.sparrowwallet.drongo.Utils;
import com.sparrowwallet.drongo.protocol.BlockHeader;
import com.sparrowwallet.drongo.protocol.HeaderChainState;
import com.sparrowwallet.drongo.protocol.HeaderCheckpoints;
import com.sparrowwallet.sparrow.SparrowWallet;
import com.sparrowwallet.sparrow.io.Server;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the pinned header hashes compiled into drongo against live Electrum servers. No public server follows this chain on mainnet, so the
 * servers to ask are given in the CHECKPOINT_SERVERS environment variable as a comma separated list such as ssl://electrs.home:50002; the pins
 * all lie before the BLAKE2b activation height, so any server for this chain can confirm them. This is a release checklist step rather than a unit
 * test - it needs the network and it is checking data, not code - so it is tagged out of the default test task and run with the verifyCheckpoint task.
 * <p>
 * A server that cannot be reached is skipped; a server that answers with a different chain fails the run. Checkpoint generation is a derivation from a
 * locally validated header chain, so this confirms independently that what was derived matches what the network says, and that the last pin is buried.
 */
@Tag("checkpoint")
public class HeaderCheckpointVerificationTest {
    /**
     * The number of blocks the last pinned header must be buried by. A pin that is later orphaned would have every install refuse the real chain at
     * that height, so a period is only pinned once it is beyond any plausible reorg.
     */
    private static final int CHECKPOINT_BURIAL_DEPTH = 6;

    private static final int PINS_VERIFIED = 3;
    private static final int MINIMUM_RESPONDERS = 3;

    @TempDir
    private static Path tempHome;

    @BeforeAll
    public static void setUp() {
        //Config.get() caches its instance statically for the life of the JVM, so keep this test from loading the developer's real config
        System.setProperty(SparrowWallet.APP_HOME_PROPERTY, tempHome.toString());
    }

    @AfterAll
    public static void tearDownAll() {
        System.clearProperty(SparrowWallet.APP_HOME_PROPERTY);
    }

    @Test
    public void verifyMainnetCheckpoints() {
        verifyCheckpoints(Network.MAINNET);
    }

    @Test
    public void verifyTestnetCheckpoints() {
        verifyCheckpoints(Network.TESTNET);
    }

    @Test
    public void verifyTestnet4Checkpoints() {
        verifyCheckpoints(Network.TESTNET4);
    }

    @Test
    public void verifyTestnet5Checkpoints() {
        verifyCheckpoints(Network.TESTNET5);
    }

    @Test
    public void verifySignetCheckpoints() {
        verifyCheckpoints(Network.SIGNET);
    }

    private void verifyCheckpoints(Network network) {
        Network.set(network);

        HeaderCheckpoints checkpoints = network.getHeaderCheckpoints();
        List<Server> servers = getServers(network);
        //Mainnet is what is released, so it must be verified; the test networks are verified where servers for them are given
        if(network != Network.MAINNET) {
            Assumptions.assumeFalse(servers.isEmpty(), "No CHECKPOINT_SERVERS_" + network.name() + " given, skipping " + network);
        }
        assertTrue(!servers.isEmpty(), "No servers to verify the " + network + " checkpoints against: set CHECKPOINT_SERVERS");

        List<String> unreachable = new ArrayList<>();
        int responders = 0;
        for(Server server : servers) {
            try {
                verifyAgainstServer(server, checkpoints);
                responders++;
            } catch(AssertionError e) {
                throw new AssertionError(server.getHostAndPort() + " disagrees with the " + network + " checkpoints: " + e.getMessage(), e);
            } catch(Exception e) {
                unreachable.add(server.getHostAndPort() + " (" + e.getMessage() + ")");
            }
        }

        int required = Math.min(MINIMUM_RESPONDERS, servers.size());
        assertTrue(responders >= required, "Only " + responders + " of " + servers.size() + " " + network + " servers responded, at least " + required
                + " are needed to confirm the checkpoints. Unreachable: " + unreachable);
    }

    /**
     * The servers to verify a network's checkpoints against: CHECKPOINT_SERVERS for mainnet, and CHECKPOINT_SERVERS_ with the network's name
     * appended (CHECKPOINT_SERVERS_TESTNET4 and so on) for the others. No public server is offered on any network.
     */
    static List<Server> getServers(Network network) {
        String variable = network == Network.MAINNET ? "CHECKPOINT_SERVERS" : "CHECKPOINT_SERVERS_" + network.name();
        String configured = System.getenv(variable);
        List<Server> servers = new ArrayList<>();
        if(configured != null) {
            for(String url : configured.split(",")) {
                if(!url.isBlank()) {
                    servers.add(Server.fromString(url.trim()));
                }
            }
        }
        return servers;
    }

    private void verifyAgainstServer(Server server, HeaderCheckpoints checkpoints) throws Exception {
        try(CloseableTransport transport = server.getProtocol().getTransport(server.getHostAndPort())) {
            transport.connect();
            Thread reader = new Thread(() -> {
                try {
                    ((TcpTransport)transport).readInputLoop();
                } catch(ServerException e) {
                    //Expected once the transport is closed
                }
            }, "CheckpointVerificationReadThread");
            reader.setDaemon(true);
            reader.start();

            ElectrumServerRpc rpc = new SimpleElectrumServerRpc();
            rpc.getServerVersion(transport, "Sparrow", ElectrumServer.SUPPORTED_VERSIONS);

            //The last pin must be buried, which is established by the server having the headers above it rather than by its announced tip
            int maxHeight = checkpoints.getMaxHeight();
            BlockHeaders buried = rpc.getBlockHeadersChunk(transport, maxHeight, CHECKPOINT_BURIAL_DEPTH + 1);
            assertEquals(CHECKPOINT_BURIAL_DEPTH + 1, buried.count, "The last pinned header at height " + maxHeight + " is not buried by " + CHECKPOINT_BURIAL_DEPTH + " blocks");

            for(int i = 0; i < PINS_VERIFIED; i++) {
                int pinnedHeight = maxHeight - (i * HeaderChainState.RETARGET_INTERVAL);
                if(pinnedHeight <= 0) {
                    break;
                }

                BlockHeaders pair = rpc.getBlockHeadersChunk(transport, pinnedHeight, 2);
                assertEquals(2, pair.count, "Server did not return the pinned header at height " + pinnedHeight + " and the one above it");
                BlockHeader pinned = header(pair, 0);
                BlockHeader above = header(pair, 1);

                assertTrue(pinned.verifyProofOfWork(), "Header at height " + pinnedHeight + " does not meet its claimed proof of work target");
                assertTrue(above.verifyProofOfWork(), "Header at height " + (pinnedHeight + 1) + " does not meet its claimed proof of work target");
                assertEquals(pinned.getHash(), above.getPrevBlockHash(), "Header at height " + (pinnedHeight + 1) + " does not link to the header below it");
                assertEquals(checkpoints.getHash(pinnedHeight), pinned.getHash(), "Pinned hash at height " + pinnedHeight);
                assertEquals(checkpoints.getBitsAfter(pinnedHeight), above.getDifficultyTarget(), "Pinned target following height " + pinnedHeight);
            }
        }
    }

    private BlockHeader header(BlockHeaders blockHeaders, int index) {
        //getHeaders splits the whole response, and refuses a count that does not match it
        return blockHeaders.getHeaders(blockHeaders.count).get(index);
    }

    @AfterEach
    public void tearDown() {
        Network.set(null);
    }
}
