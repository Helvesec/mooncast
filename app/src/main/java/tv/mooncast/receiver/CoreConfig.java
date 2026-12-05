package tv.mooncast.receiver;

import tv.mooncast.receiver.airplay.ReceiverConfig;
import tv.mooncast.receiver.airplay.DacpDiscovery;
import tv.mooncast.receiver.airplay.ReceiverIdentity;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.protocol.PairedSenders;
import tv.mooncast.receiver.protocol.PairingCodeListener;

/**
 * What the app asks of the receiver core each time it starts one: the rules of the app,
 * and what a bench imposes for a trial in their place.
 */
final class CoreConfig {
    private static final int ANNOUNCED_REFRESH_RATE = 60;
    private static final int ANNOUNCED_MAX_FPS = 60;

    private CoreConfig() {}

    /**
     * @param name the name the receiver is announced under
     * @param port the control port to listen on
     * @param announced the screen size senders are told
     * @param bench the options of a bench; {@link BenchOptions#NONE} outside a trial
     * @param codes the screen that shows a pairing code
     * @param remembered the senders that paired by a code
     * @param senderConnected told by the core, on its thread, of every sender that connects
     */
    static ReceiverConfig of(String name, ReceiverIdentity identity, int port,
            DisplaySize announced, BenchOptions bench, PairingCodeListener codes,
            PairedSenders remembered, Runnable senderConnected, DacpDiscovery dacpDiscovery,
            ReceiverLog log) {
        ReceiverConfig.Builder config = ReceiverConfig.builder(name, identity)
                .controlPort(port)
                .display(announced.width, announced.height, ANNOUNCED_REFRESH_RATE,
                        ANNOUNCED_MAX_FPS)
                .trustProxyHeader(bench.trustProxyHeader)
                .mediaPlayback(bench.mediaPlayback)
                // The music screen shows a track, and senders are asked for theirs:
                // an iPhone was seen to send it on 16 November 2026. A bench takes
                // that away.
                .trackInfo(bench.trackInfo)
                .pairingCodes(codes)
                .pairedSenders(remembered)
                .requirePairingCode(AccessRule.codeRequired(bench.requireCode))
                .onSenderConnected(senderConnected)
                .dacpDiscovery(dacpDiscovery)
                .log(log);
        if (bench.hasSessionPorts()) {
            config.sessionPorts(bench.eventPort(), bench.videoPort(),
                    bench.audioDataPort(), bench.audioControlPort(), bench.timingPort());
        }
        // Said at every start, not only when a bench asks: a receiver the system started
        // again runs under no option, and nothing else in the journal would tell.
        log.info(AccessRule.told(bench.requireCode));
        return config.build();
    }
}
