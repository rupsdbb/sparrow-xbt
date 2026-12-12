package com.sparrowwallet.sparrow.net;

import com.sparrowwallet.drongo.Network;
import com.sparrowwallet.drongo.protocol.BlockHeader;
import com.sparrowwallet.drongo.protocol.HeaderChainState;
import com.sparrowwallet.sparrow.SparrowWallet;
import com.sparrowwallet.sparrow.io.Server;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies the live mainnet chain each CHECKPOINT_SERVERS server holds, from the retarget boundary before the BLAKE2b activation height to its tip,
 * under the full header rules: links, proof of work (SHA256d below the activation height, BLAKE2b from it), retargets and the one-off target shift.
 * A release checklist step like the checkpoint verification, so it is tagged out of the default test task and run with verifyCheckpoint.
 */
@Tag("checkpoint")
public class LiveChainVerificationTest {
    private static final int BOUNDARY = 961632;     //the retarget boundary below activation at 961640
    private static final int CHUNK = 2016;

    @TempDir
    private static Path tempHome;

    @BeforeAll
    public static void setUp() {
        System.setProperty(SparrowWallet.APP_HOME_PROPERTY, tempHome.toString());
        Network.set(Network.MAINNET);
    }

    @AfterAll
    public static void tearDown() {
        Network.set(null);
        System.clearProperty(SparrowWallet.APP_HOME_PROPERTY);
    }

    @Test
    public void verifyChainAcrossTheFork() throws Exception {
        List<Server> servers = HeaderCheckpointVerificationTest.getServers(Network.MAINNET);
        assertFalse(servers.isEmpty(), "No servers to verify the chain against: set CHECKPOINT_SERVERS");
        assertEquals(961640, Network.MAINNET.getBlake2bHeight());

        for(Server server : servers) {
            verify(server);
        }
    }

    private void verify(Server server) throws Exception {
        try(CloseableTransport transport = server.getProtocol().getTransport(server.getHostAndPort())) {
            transport.connect();
            Thread reader = new Thread(() -> {
                try {
                    ((TcpTransport)transport).readInputLoop();
                } catch(ServerException e) {
                    //Expected once the transport is closed
                }
            }, "LiveChainVerificationReadThread");
            reader.setDaemon(true);
            reader.start();

            ElectrumServerRpc rpc = new SimpleElectrumServerRpc();
            rpc.getServerVersion(transport, "Sparrow", ElectrumServer.SUPPORTED_VERSIONS);

            BlockHeaders seed = rpc.getBlockHeadersChunk(transport, BOUNDARY - 1, 2);
            List<BlockHeader> pair = seed.getHeaders(2);
            assertNotNull(pair, server.getHostAndPort() + " returned malformed headers at " + (BOUNDARY - 1));
            HeaderChainState state = new HeaderChainState(BOUNDARY - 1, pair.get(0).getHash(), pair.get(1).getDifficultyTarget());

            int height = BOUNDARY, v1 = 0, v2 = 0;
            while(true) {
                BlockHeaders chunk = rpc.getBlockHeadersChunk(transport, height, CHUNK);
                if(chunk.count == 0) {
                    break;
                }
                List<BlockHeader> headers = chunk.getHeaders(chunk.count);
                assertNotNull(headers, server.getHostAndPort() + " returned malformed headers from " + height);
                for(BlockHeader header : headers) {
                    state.add(header);
                    if(header.isHeaderV2()) {
                        v2++;
                    } else {
                        v1++;
                    }
                }
                height += chunk.count;
                if(chunk.count < CHUNK) {
                    break;
                }
            }

            assertEquals(961640 - BOUNDARY, v1, server.getHostAndPort() + ": every header from the activation height on must be v2");
            assertTrue(v2 > 0, server.getHostAndPort() + " holds no headers past the activation height");
            System.out.println(server.getHostAndPort() + ": verified " + BOUNDARY + ".." + state.getHeight() + " (" + v1 + " v1, " + v2 + " v2)");
        }
    }
}
