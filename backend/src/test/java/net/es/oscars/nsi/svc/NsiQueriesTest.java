package net.es.oscars.nsi.svc;

import net.es.nsi.lib.soap.gen.nsi_2_0.connection.types.LifecycleStateEnumType;
import net.es.nsi.lib.soap.gen.nsi_2_0.connection.types.ProvisionStateEnumType;
import net.es.nsi.lib.soap.gen.nsi_2_0.connection.types.QueryType;
import net.es.nsi.lib.soap.gen.nsi_2_0.connection.types.ReservationStateEnumType;
import net.es.oscars.nsi.db.NsiMappingRepository;
import net.es.oscars.nsi.ent.NsiMapping;
import org.junit.Test;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class NsiQueriesTest {
    private final NsiMappingRepository repository = mock(NsiMappingRepository.class);
    private final NsiQueries queries = new NsiQueries(repository, mock(NsiMappingService.class),
            mock(NsiRequestManager.class));

    @Test
    public void filteredProbeDoesNotLoadAllMappings() throws Exception {
        QueryType query = new QueryType();
        query.getGlobalReservationId().add("urn:stackv:health-probe");

        assertTrue(queries.querySummary(query, new HashMap<>()).getReservation().isEmpty());
        verify(repository).findByNsiGri("urn:stackv:health-probe");
        verify(repository, never()).findAll();
    }

    @Test
    public void unfilteredQueryBackfillsLegacyRowsAndOmitsOldTerminatedRows() throws Exception {
        NsiMapping legacy = terminated("legacy", null);
        NsiMapping old = terminated("old", Instant.now().minusSeconds(7200));
        when(repository.findAll()).thenReturn(List.of(legacy, old));

        var reservations = queries.querySummary(new QueryType(), new HashMap<>()).getReservation();

        assertEquals(1, reservations.size());
        assertEquals("legacy", reservations.getFirst().getConnectionId());
        assertNotNull(legacy.getLastModified());
        verify(repository, times(1)).findAll();
    }

    private static NsiMapping terminated(String id, Instant lastModified) {
        return NsiMapping.builder().nsiConnectionId(id).nsiGri(id).oscarsConnectionId(id).nsaId("requester")
                .dataplaneVersion(1).lifecycleState(LifecycleStateEnumType.TERMINATED)
                .provisionState(ProvisionStateEnumType.RELEASED).reservationState(ReservationStateEnumType.RESERVE_START)
                .lastModified(lastModified).build();
    }
}
