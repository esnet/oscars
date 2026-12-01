package net.es.oscars.topo.pop;

import io.opentelemetry.api.OpenTelemetry;
import net.es.oscars.app.props.FeaturesProperties;
import net.es.oscars.app.props.StartupProperties;
import net.es.oscars.topo.svc.ConsistencyService;
import net.es.oscars.topo.svc.TopoGenerator;
import net.es.oscars.topo.svc.TopologyStore;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import org.springframework.core.io.FileSystemResource;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertNotNull;
import static org.mockito.Mockito.*;

public class TopoPopulatorStandaloneTest {
    @Rule public TemporaryFolder directory = new TemporaryFolder();
    @Test
    public void loadsStandaloneTopologyFromFilesystem() throws Exception {
        Path topology = directory.getRoot().toPath().resolve("topology.json");
        Files.writeString(topology, "{\"devices\":[],\"adjcies\":[]}");
        StartupProperties startup = mock(StartupProperties.class);
        when(startup.getStandalone()).thenReturn(true);
        TopoGenerator generator = mock(TopoGenerator.class);
        TopoPopulator populator = new TopoPopulator(mock(TopologyStore.class),
                mock(ConsistencyService.class), startup, OpenTelemetry.noop(),
                mock(FeaturesProperties.class), generator);
        populator.standaloneTopologyResource = new FileSystemResource(topology);

        assertNotNull(populator.loadTopology(null));
        verifyNoInteractions(generator);
    }
}
