package net.es.oscars.soap;

import jakarta.xml.ws.Holder;
import net.es.nsi.lib.soap.gen.nsi_2_0.connection.ifce.Error;
import net.es.nsi.lib.soap.gen.nsi_2_0.connection.types.QuerySummaryConfirmedType;
import net.es.nsi.lib.soap.gen.nsi_2_0.connection.types.QueryType;
import net.es.nsi.lib.soap.gen.nsi_2_0.framework.headers.CommonHeaderType;
import net.es.nsi.lib.soap.gen.nsi_2_0.framework.types.ServiceExceptionType;
import net.es.oscars.nsi.beans.NsiErrors;
import net.es.oscars.nsi.svc.NsiAsyncQueue;
import net.es.oscars.nsi.svc.NsiConnectionEventService;
import net.es.oscars.nsi.svc.NsiHeaderUtils;
import net.es.oscars.nsi.svc.NsiMappingService;
import net.es.oscars.nsi.svc.NsiNotifications;
import net.es.oscars.nsi.svc.NsiQueries;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class NsiProviderQueryLimitTest {
    private final NsiQueries queries = mock(NsiQueries.class);
    private final NsiHeaderUtils headers = mock(NsiHeaderUtils.class);
    private final NsiProvider provider = new NsiProvider(mock(NsiAsyncQueue.class), mock(NsiMappingService.class),
            headers, queries, mock(NsiNotifications.class), mock(NsiConnectionEventService.class), 1);

    @Test
    public void rejectsExcessRequestsBeforeCallingQueryService() throws Exception {
        CountDownLatch admitted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        QuerySummaryConfirmedType response = new QuerySummaryConfirmedType();
        when(queries.querySummary(any(), anyMap())).thenAnswer(invocation -> {
            admitted.countDown();
            assertTrue(release.await(5, TimeUnit.SECONDS));
            return response;
        });
        ServiceExceptionType overloaded = new ServiceExceptionType();
        overloaded.setErrorId(NsiErrors.UNAVAIL_ERROR.toString());
        when(headers.makeSvcExcpType(anyString(), eq(NsiErrors.UNAVAIL_ERROR), anyList(), isNull()))
                .thenReturn(overloaded);

        try (var executor = Executors.newSingleThreadExecutor()) {
            var first = executor.submit(this::query);
            try {
                assertTrue(admitted.await(5, TimeUnit.SECONDS));
                Error rejection = assertThrows(Error.class, this::query);
                assertEquals(NsiErrors.UNAVAIL_ERROR.toString(), rejection.getFaultInfo().getServiceException().getErrorId());
                verify(queries, times(1)).querySummary(any(), anyMap());
            } finally {
                release.countDown();
            }
            assertSame(response, first.get(5, TimeUnit.SECONDS));
            assertSame(response, query());
        }
    }

    @Test
    public void releasesPermitWhenQueryFails() throws Exception {
        QuerySummaryConfirmedType response = new QuerySummaryConfirmedType();
        when(queries.querySummary(any(), anyMap())).thenThrow(new IllegalStateException()).thenReturn(response);

        assertThrows(IllegalStateException.class, this::query);
        assertSame(response, query());
    }

    private QuerySummaryConfirmedType query() throws Error {
        return provider.querySummarySync(new QueryType(), new Holder<>(new CommonHeaderType()));
    }
}
