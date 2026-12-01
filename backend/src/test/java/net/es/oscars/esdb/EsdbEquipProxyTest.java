package net.es.oscars.esdb;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.*;

public class EsdbEquipProxyTest {
    @Test
    public void resolvesFiltersForEachEsdbInstance() throws Exception {
        ESDBProxy esdb = mock(ESDBProxy.class);
        when(esdb.gqlEquipmentRoleUuidByName("Core Router")).thenReturn("role-id");
        when(esdb.gqlEquipmentStateUuidByName("Production")).thenReturn("state-id");
        EsdbEquipProxy proxy = spy(new EsdbEquipProxy(esdb));
        doReturn(List.of()).when(proxy).gqlEsdbEquipmentList(null, null, null, null, null,
                List.of("role-id"), List.of("state-id"));

        proxy.gqlEsdbEquipmentList();

        verify(proxy).gqlEsdbEquipmentList(null, null, null, null, null,
                List.of("role-id"), List.of("state-id"));
    }

    @Test
    public void missingFilterFailsInsteadOfQueryingUnrestrictedEquipment() {
        ESDBProxy esdb = mock(ESDBProxy.class);
        when(esdb.gqlEquipmentStateUuidByName("Production")).thenReturn("state-id");
        EsdbEquipProxy proxy = new EsdbEquipProxy(esdb);

        assertThrows(IllegalStateException.class, proxy::gqlEsdbEquipmentList);
        verify(esdb, never()).createGraphqlClient();
    }
}
