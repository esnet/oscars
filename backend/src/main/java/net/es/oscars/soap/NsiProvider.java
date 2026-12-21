package net.es.oscars.soap;

import jakarta.xml.ws.Holder;
import lombok.extern.slf4j.Slf4j;
import net.es.nsi.lib.soap.gen.nsi_2_0.connection.types.*;
import net.es.nsi.lib.soap.gen.nsi_2_0.connection.ifce.Error;
import net.es.nsi.lib.soap.gen.nsi_2_0.connection.ifce.ServiceException;
import net.es.nsi.lib.soap.gen.nsi_2_0.connection.provider.ConnectionProviderPort;
import net.es.nsi.lib.soap.gen.nsi_2_0.framework.headers.CommonHeaderType;
import net.es.nsi.lib.soap.gen.nsi_2_0.framework.types.ServiceExceptionType;
import net.es.oscars.app.exc.NsiException;
import net.es.oscars.nsi.beans.NsiConnectionEventType;
import net.es.oscars.nsi.beans.NsiErrors;
import net.es.oscars.nsi.ent.NsiConnectionEvent;
import net.es.oscars.nsi.svc.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.Semaphore;

@Slf4j
@Component
public class NsiProvider implements ConnectionProviderPort {
    private final NsiAsyncQueue queue;
    private final NsiMappingService nsiMappingService;
    private final NsiHeaderUtils nsiHeaderUtils;
    private final NsiQueries nsiQueries;
    private final NsiNotifications nsiNotifications;
    private final NsiConnectionEventService nsiConnectionEventService;
    private final Semaphore querySummaryPermits;

    public NsiProvider(NsiAsyncQueue queue, NsiMappingService nsiMappingService, NsiHeaderUtils nsiHeaderUtils,
                       NsiQueries nsiQueries, NsiNotifications nsiNotifications,
                       NsiConnectionEventService nsiConnectionEventService,
                       @Value("${nsi.query-summary-sync.max-concurrent:0}") int maxConcurrentQuerySummaries) {
        this.queue = queue;
        this.nsiMappingService = nsiMappingService;
        this.nsiHeaderUtils = nsiHeaderUtils;
        this.nsiQueries = nsiQueries;
        this.nsiNotifications = nsiNotifications;
        this.nsiConnectionEventService = nsiConnectionEventService;
        if (maxConcurrentQuerySummaries < 0) {
            throw new IllegalArgumentException("nsi.query-summary-sync.max-concurrent must be non-negative");
        }
        this.querySummaryPermits = maxConcurrentQuerySummaries == 0 ? null : new Semaphore(maxConcurrentQuerySummaries);
    }

/* ================================== RESERVE SECTION ==================================
   Only one function here, validates and puts item in the queue
*/

    @Override
    public ReserveResponseType reserve(ReserveType reserve, Holder<CommonHeaderType> header) throws ServiceException {

        ReserveResponseType rrt = new ReserveResponseType();
        String nsiConnectionId = reserve.getConnectionId();
        if (nsiConnectionId == null || nsiConnectionId.isEmpty()) {
            nsiConnectionId = UUID.randomUUID().toString();
            log.info("created a new nsiConnectionId {}", nsiConnectionId);
        }

        rrt.setConnectionId(nsiConnectionId);
        reserve.setConnectionId(nsiConnectionId);

        nsiConnectionEventService.save(NsiConnectionEvent.builder()
                .type(NsiConnectionEventType.RESERVE_RECEIVED)
                .version(reserve.getCriteria().getVersion())
                .nsiConnectionId(nsiConnectionId)
                .timestamp(Instant.now())
                .build());

        try {
            // we process the header
            nsiHeaderUtils.processHeader(header.value, true);
        } catch (NsiException e) {
            String errMsg = e.getMessage();
            ServiceExceptionType sExcTpe = nsiHeaderUtils.makeSvcExcpType(e.getMessage(), e.getError(), new ArrayList<>(), reserve.getConnectionId());
            throw new ServiceException(errMsg, sExcTpe);
        }

        // add our item to the work queue
        NsiAsyncQueue.Reserve asyncItem = NsiAsyncQueue.Reserve.builder()
                .header(header.value)
                .reserve(reserve)
                .build();
        queue.add(asyncItem);
        log.info("added reserve task to queue for {}", nsiConnectionId);

        nsiHeaderUtils.makeResponseHeader(header.value);
        return rrt;
    }

    /* ================================== QUERY SECTION ==================================
    provision(), release(), reserveCommit(), reserveAbort(), terminate() all pass to asyncGeneric()
    asyncGeneric() does validation and adds to queue
    */

    @Override
    public GenericAcknowledgmentType provision(GenericRequestType parameters, Holder<CommonHeaderType> header) throws ServiceException {
        nsiConnectionEventService.save(NsiConnectionEvent.builder()
                .type(NsiConnectionEventType.PROVISION_RECEIVED)
                .timestamp(Instant.now())
                .nsiConnectionId(parameters.getConnectionId())
                .build());

        this.asyncGeneric(parameters, header, NsiAsyncQueue.GenericOperation.PROVISION);
        return new GenericAcknowledgmentType();
    }

    @Override
    public GenericAcknowledgmentType release(GenericRequestType parameters, Holder<CommonHeaderType> header) throws ServiceException {
        nsiConnectionEventService.save(NsiConnectionEvent.builder()
                .type(NsiConnectionEventType.RELEASE_RECEIVED)
                .timestamp(Instant.now())
                .nsiConnectionId(parameters.getConnectionId())
                .build());

        this.asyncGeneric(parameters, header, NsiAsyncQueue.GenericOperation.RELEASE);
        return new GenericAcknowledgmentType();
    }

    @Override
    public GenericAcknowledgmentType reserveCommit(GenericRequestType parameters, Holder<CommonHeaderType> header) throws ServiceException {
        nsiConnectionEventService.save(NsiConnectionEvent.builder()
                .type(NsiConnectionEventType.RESERVE_COMMIT_RECEIVED)
                .timestamp(Instant.now())
                .nsiConnectionId(parameters.getConnectionId())
                .build());

        this.asyncGeneric(parameters, header, NsiAsyncQueue.GenericOperation.RESV_COMMIT);
        return new GenericAcknowledgmentType();
    }

    @Override
    public GenericAcknowledgmentType reserveAbort(GenericRequestType parameters, Holder<CommonHeaderType> header) throws ServiceException {
        nsiConnectionEventService.save(NsiConnectionEvent.builder()
                .type(NsiConnectionEventType.RESERVE_ABORT_RECEIVED)
                .timestamp(Instant.now())
                .nsiConnectionId(parameters.getConnectionId())
                .build());
        this.asyncGeneric(parameters, header, NsiAsyncQueue.GenericOperation.RESV_ABORT);
        return new GenericAcknowledgmentType();
    }

    @Override
    public GenericAcknowledgmentType terminate(GenericRequestType parameters, Holder<CommonHeaderType> header) throws ServiceException {
        nsiConnectionEventService.save(NsiConnectionEvent.builder()
                .type(NsiConnectionEventType.TERMINATE_RECEIVED)
                .timestamp(Instant.now())
                .nsiConnectionId(parameters.getConnectionId())
                .build());

        this.asyncGeneric(parameters, header, NsiAsyncQueue.GenericOperation.TERMINATE);
        return new GenericAcknowledgmentType();
    }


    // handles multiple async generic operations
    private void asyncGeneric(GenericRequestType parameters, Holder<CommonHeaderType> header, NsiAsyncQueue.GenericOperation operation)
            throws ServiceException {
        // first we check if we got a connectionId
        String nsiConnectionId = parameters.getConnectionId();
        if (nsiConnectionId == null || nsiConnectionId.isEmpty()) {
            String errMsg = "missing connection ID";
            ServiceExceptionType sExcTpe = nsiHeaderUtils.makeSvcExcpType(errMsg, NsiErrors.MISSING_PARAM_ERROR, new ArrayList<>(), nsiConnectionId);
            throw new ServiceException(errMsg, sExcTpe);
        }

        try {
            // then we check if it matches an NSI mapping; all our generic operations need to match
            nsiMappingService.getMapping(nsiConnectionId);
            // then we process the header
            nsiHeaderUtils.processHeader(header.value, true);
        } catch (NsiException e) {
            String errMsg = e.getMessage();
            ServiceExceptionType sExcTpe = nsiHeaderUtils.makeSvcExcpType(e.getMessage(), e.getError(), new ArrayList<>(), nsiConnectionId);
            throw new ServiceException(errMsg, sExcTpe);
        }

        // finally we add our item to the work queue
        NsiAsyncQueue.Generic asyncItem = NsiAsyncQueue.Generic.builder()
                .header(header.value)
                .operation(operation)
                .nsiConnectionId(parameters.getConnectionId())
                .build();
        queue.add(asyncItem);
    }


    /* ================================== QUERY SECTION ==================================
    querySummarySync() immediately runs the query,
    querySummary() and queryRecursive() pass parameters to asyncQuery()
    asyncQuery() validates and adds to queue
    */
    @Override
    public QuerySummaryConfirmedType querySummarySync(QueryType query,
                                                      Holder<CommonHeaderType> header) throws Error {
        try {
            nsiQueries.validateQuery(query);
            // we do not want to update the requester callback URL when
            // processing the header from this sync operation
            nsiHeaderUtils.processHeader(header.value, false);
            if (querySummaryPermits != null && !querySummaryPermits.tryAcquire()) {
                String message = "Too many concurrent NSI summary queries";
                GenericErrorType fault = new GenericErrorType();
                fault.setServiceException(nsiHeaderUtils.makeSvcExcpType(message, NsiErrors.UNAVAIL_ERROR, new ArrayList<>(), null));
                throw new Error(message, fault);
            }
            try {
                QuerySummaryConfirmedType result = nsiQueries.querySummary(query, nsiMappingService.getInitialReserveMappings());
                nsiHeaderUtils.makeResponseHeader(header.value);
                return result;
            } finally {
                if (querySummaryPermits != null) {
                    querySummaryPermits.release();
                }
            }

        } catch (NsiException ex) {
            log.error(ex.getMessage(), ex);
            throw new Error(ex.getMessage(), ex);
        }
    }

    @Override
    public GenericAcknowledgmentType querySummary(QueryType query, Holder<CommonHeaderType> header) throws ServiceException {
        this.asyncQuery(query, header);
        return new GenericAcknowledgmentType();
    }


    // handles async query operations
    private void asyncQuery(QueryType query, Holder<CommonHeaderType> header)
            throws ServiceException {

        try {
            // We validate the query
            nsiQueries.validateQuery(query);
            // then we process the header
            nsiHeaderUtils.processHeader(header.value, true);
        } catch (NsiException e) {
            String errMsg = e.getMessage();
            ServiceExceptionType sExcTpe = nsiHeaderUtils.makeSvcExcpType(e.getMessage(), e.getError(), new ArrayList<>(), "");
            throw new ServiceException(errMsg, sExcTpe);
        }

        // finally we add our item to the work queue
        NsiAsyncQueue.Query asyncItem = NsiAsyncQueue.Query.builder()
                .header(header.value)
                .query(query)
                .build();
        queue.add(asyncItem);
    }

    /* ================================== NOTIFICATIONS ================================== */
    @Override
    public QueryNotificationConfirmedType queryNotificationSync(QueryNotificationType query,
                                                                Holder<CommonHeaderType> header) throws Error {
        try {
            log.info("starting queryNotificationSync");
            // we do not want to update the requester callback URL when
            // processing the header from this sync operation
            nsiHeaderUtils.processHeader(header.value, false);
            QueryNotificationConfirmedType qnct = nsiNotifications.queryNotificationSync(query);
            nsiHeaderUtils.makeResponseHeader(header.value);
            return qnct;

        } catch (NsiException ex) {
            log.error(ex.getMessage(), ex);
            throw new Error(ex.getMessage(), ex);
        }
    }

    /* ================================== UNIMPLEMENTED SECTION ================================== */
    @Override
    public GenericAcknowledgmentType queryRecursive(QueryType query, Holder<CommonHeaderType> header) throws ServiceException {
        // do we even ever use recursive query?
        throw new ServiceException(NsiErrors.UNIMPLEMENTED + " - not implemented");
    }

    @Override
    public GenericAcknowledgmentType queryNotification(QueryNotificationType queryNotification,
                                                       Holder<CommonHeaderType> header) throws ServiceException {
        throw new ServiceException(NsiErrors.UNIMPLEMENTED + " - not implemented");
    }

    @Override
    public QueryResultConfirmedType queryResultSync(QueryResultType queryResultSync,
                                                    Holder<CommonHeaderType> header) throws Error {
        throw new Error(NsiErrors.UNIMPLEMENTED + " - not implemented");
    }

    @Override
    public GenericAcknowledgmentType queryResult(QueryResultType queryResult,
                                                 Holder<CommonHeaderType> header) throws ServiceException {
        throw new ServiceException(NsiErrors.UNIMPLEMENTED + " - not implemented");
    }


}
