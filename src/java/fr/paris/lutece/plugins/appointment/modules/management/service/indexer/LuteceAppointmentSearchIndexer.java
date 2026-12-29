/*
 * Copyright (c) 2002-2022, City of Paris
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions
 * are met:
 *
 *  1. Redistributions of source code must retain the above copyright notice
 *     and the following disclaimer.
 *
 *  2. Redistributions in binary form must reproduce the above copyright notice
 *     and the following disclaimer in the documentation and/or other materials
 *     provided with the distribution.
 *
 *  3. Neither the name of 'Mairie de Paris' nor 'Lutece' nor the names of its
 *     contributors may be used to endorse or promote products derived from
 *     this software without specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
 * AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
 * IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE
 * ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDERS OR CONTRIBUTORS BE
 * LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR
 * CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF
 * SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS
 * INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN
 * CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 * ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE
 * POSSIBILITY OF SUCH DAMAGE.
 *
 * License 1.0
 */
package fr.paris.lutece.plugins.appointment.modules.management.service.indexer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.Initialized;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.servlet.ServletContext;

import org.apache.commons.collections.CollectionUtils;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.FieldType;
import org.apache.lucene.document.IntPoint;
import org.apache.lucene.document.LongPoint;
import org.apache.lucene.document.NumericDocValuesField;
import org.apache.lucene.document.SortedDocValuesField;
import org.apache.lucene.document.StoredField;
import org.apache.lucene.document.StringField;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.store.Directory;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.search.Query;
import org.apache.lucene.util.BytesRef;

import fr.paris.lutece.plugins.appointment.business.appointment.Appointment;
import fr.paris.lutece.plugins.appointment.business.appointment.AppointmentHome;
import fr.paris.lutece.plugins.appointment.business.form.Form;
import fr.paris.lutece.plugins.appointment.business.form.FormHome;
import fr.paris.lutece.plugins.appointment.business.user.User;
import fr.paris.lutece.plugins.appointment.business.user.UserHome;
import fr.paris.lutece.plugins.appointment.modules.management.business.search.AppointmentSearchItem;
import fr.paris.lutece.plugins.appointment.service.AppointmentService;
import fr.paris.lutece.plugins.appointment.web.dto.AppointmentDTO;
import fr.paris.lutece.plugins.appointment.web.dto.AppointmentFilterDTO;
import fr.paris.lutece.plugins.workflowcore.business.state.State;
import fr.paris.lutece.plugins.workflowcore.service.state.StateService;
import fr.paris.lutece.plugins.appointment.modules.management.business.indexer.AppointmentIndexerAction;
import fr.paris.lutece.plugins.appointment.modules.management.business.indexer.AppointmentIndexerActionHome;
import fr.paris.lutece.portal.business.indexeraction.IndexerAction;
import fr.paris.lutece.portal.service.init.AppInit;
import fr.paris.lutece.portal.service.i18n.I18nService;
import fr.paris.lutece.portal.service.message.SiteMessageException;
import fr.paris.lutece.portal.service.search.IndexationService;
import fr.paris.lutece.portal.service.search.SearchItem;
import fr.paris.lutece.portal.service.util.RepeatedErrorLog;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import fr.paris.lutece.portal.service.util.AppPropertiesService;

/**
 * Appointment global indexer
 */
@ApplicationScoped
public class LuteceAppointmentSearchIndexer implements IAppointmentSearchIndexer
{
    private static final Logger LOGGER = LogManager.getLogger( );
    private static final RepeatedErrorLog DOCUMENT_ERRORS = new RepeatedErrorLog( LOGGER );
    private static final RepeatedErrorLog RUN_ERRORS = new RepeatedErrorLog( LOGGER );
    private static final String KEY_DOCUMENT = "document";
    private static final String KEY_RUN = "run";
    private static final String KEY_ID = "id";

    private static final String APPOINTMENTS = "appointments";
    private static final String PROPERTY_TYPE_LABEL_APPOINTMENTS = "module.appointment.management.search.type.appointments";
    private static final String SUFIX_UID_APPOINTMENTS = "_appointment";
    private static final String INDEXER_NAME = "AppointmentIndexer";
    private static final String INDEXER_DESCRIPTION = "Indexer service for appointment";
    private static final String INDEXER_VERSION = "1.0.0";
    private static final String PROPERTY_INDEXER_ENABLE = "appointment-management.globalIndexer.enable";
    private static final int TAILLE_LOT = AppPropertiesService.getPropertyInt( "appointment-management.index.writer.commit.size", 100 );
    private static final String PROPERTY_STARTUP_WAIT = "appointment-management.globalIndexer.startupWaitSeconds";
    private static final int DEFAULT_STARTUP_WAIT = 3600;
    private static final long STARTUP_POLL_DELAY = 2000L;
    private static final String THREAD_INITIAL_INDEXING = "appointment-management-initial-indexing";

    @Inject
    private LuceneAppointmentIndexFactory _luceneAppointmentIndexFactory;
    private IndexWriter _indexWriter;

    @Inject
    private Instance<StateService> _stateServiceInstance;

    private static AtomicBoolean _bIndexIsRunning = new AtomicBoolean( false );
    private static AtomicBoolean _bIndexToLunch = new AtomicBoolean( false );

    private static final Object LOCK = new Object( );

    /**
     * CDI startup observer - registers the indexer when the application starts, and builds the whole index in the
     * background when the index directory holds none (a fresh site, a site migrated from v7, a new node, an index
     * directory wiped by a redeployment): the core only rebuilds indexers when its own index is missing.
     * <p>
     * Nothing is read from the database on the startup thread: an exception thrown here would fail the whole
     * deployment, whereas the core answers 503 while its startup is failed (database not reachable). The background
     * task waits for the services to be started before it reads anything.
     * </p>
     * @param context the servlet context
     */
    public void onStartup( @Observes @Initialized( ApplicationScoped.class ) ServletContext context )
    {
        IndexationService.registerIndexer( this );
        if ( isEnable( ) )
        {
            startThread( this::buildMissingIndex, THREAD_INITIAL_INDEXING );
        }
    }

    /**
     * Background task of the startup: once the services are started, builds the whole index when the index directory
     * holds none. Any error is logged, never thrown.
     */
    void buildMissingIndex( )
    {
        try
        {
            if ( !waitForServicesStarted( ) )
            {
                LOGGER.error( "The Lutece services are not started: the missing appointment index is not built at startup" );
                return;
            }
            if ( !isIndexPresent( ) )
            {
                LOGGER.info( "No appointment index found: building it" );
                indexDocuments( );
            }
        }
        catch( InterruptedException e )
        {
            LOGGER.error( "The build of the appointment index at startup was interrupted", e );
            Thread.currentThread( ).interrupt( );
        }
        catch( Exception e )
        {
            LOGGER.error( "Unable to build the appointment index at startup", e );
        }
    }

    /**
     * Wait until the Lutece services are started, for appointment-management.globalIndexer.startupWaitSeconds at most
     *
     * @return true when the services are started
     * @throws InterruptedException
     *             if the thread is interrupted while waiting
     */
    private boolean waitForServicesStarted( ) throws InterruptedException
    {
        long lEnd = System.currentTimeMillis( ) + 1000L * AppPropertiesService.getPropertyInt( PROPERTY_STARTUP_WAIT, DEFAULT_STARTUP_WAIT );
        while ( !isServicesStarted( ) )
        {
            if ( System.currentTimeMillis( ) >= lEnd )
            {
                return false;
            }
            Thread.sleep( STARTUP_POLL_DELAY );
        }
        return true;
    }

    /**
     * Tell whether the Lutece services are started (database reachable, plugins initialized)
     *
     * @return true when they are started
     */
    protected boolean isServicesStarted( )
    {
        return AppInit.isWebappSuccessfullyLoaded( );
    }

    /**
     * Start a daemon thread
     *
     * @param runnable
     *            the task
     * @param strName
     *            the name of the thread
     */
    protected void startThread( Runnable runnable, String strName )
    {
        Thread thread = new Thread( runnable, strName );
        thread.setDaemon( true );
        thread.start( );
    }

    /**
     * Read the identifiers of all the appointments
     *
     * @return the identifiers
     */
    protected List<Integer> findAllAppointmentIds( )
    {
        return AppointmentHome.selectAllAppointmentId( );
    }

    /**
     * Tell whether the index directory already holds an index
     *
     * @return true when an index exists
     */
    private boolean isIndexPresent( )
    {
        try ( Directory directory = _luceneAppointmentIndexFactory.getDirectory( ) )
        {
            return DirectoryReader.indexExists( directory );
        }
        catch( IOException e )
        {
            LOGGER.error( "Unable to read the appointment index directory", e );
            return true;
        }
    }

    @Override
    public String getName( )
    {
        return INDEXER_NAME;
    }

    @Override
    public String getDescription( )
    {
        return INDEXER_DESCRIPTION;
    }

    @Override
    public String getVersion( )
    {
        return INDEXER_VERSION;
    }

    @Override
    public boolean isEnable( )
    {
        return AppPropertiesService.getPropertyBoolean( PROPERTY_INDEXER_ENABLE, false );
    }

    @Override
    public List<String> getListType( )
    {
        return Collections.singletonList( APPOINTMENTS );
    }

    @Override
    public String getTypeLabel( String strType, Locale locale )
    {
        if ( APPOINTMENTS.equals( strType ) )
        {
            return I18nService.getLocalizedString( PROPERTY_TYPE_LABEL_APPOINTMENTS, locale );
        }

        return IAppointmentSearchIndexer.super.getTypeLabel( strType, locale );
    }

    @Override
    public String getSpecificSearchAppUrl( )
    {
        return "";
    }

    @Override
    public void indexDocuments( ) throws IOException, InterruptedException, SiteMessageException
    {
        // the appointments are read and the index is emptied by the indexing thread: the caller (the startup task, the
        // core indexing) never fails on the database or on the index
        _bIndexToLunch.set( true );

        if ( _bIndexIsRunning.compareAndSet( false, true ) )
        {
            new Thread( new IndexerRunnable( true ) ).start( );
        }
    }

    @Override
    public void indexDocument( int nIdAppointment, int idTask )
    {
        // the multiview index has its own queue: the core search indexing processes and removes every row of
        // core_indexer_action, which would take the change before the multiview indexer reads it
        AppointmentIndexerActionHome.create( nIdAppointment, idTask );
        if ( isEnable( ) )
        {
            // the core (global) search index is fed by the core indexing, through its own queue
            IndexationService.addIndexerAction( String.valueOf( nIdAppointment ), INDEXER_NAME, idTask );
        }

        _bIndexToLunch.set( true );
        if ( _bIndexIsRunning.compareAndSet( false, true ) )
        {
            new Thread( new IndexerRunnable( false ) ).start( );
        }
    }

    @Override
    public List<Document> getDocuments( String strIdDocument ) throws IOException, InterruptedException, SiteMessageException
    {
        int nIdAppointment;

        try
        {
            nIdAppointment = Integer.parseInt( strIdDocument );
        }
        catch( NumberFormatException ne )
        {
            DOCUMENT_ERRORS.warnWithoutException( KEY_ID, "The id of an appointment to index is not a number", ne );
            return new ArrayList<>( 0 );
        }

        AppointmentDTO appointment = AppointmentService.buildAppointmentDTOFromIdAppointment( nIdAppointment );
        if ( appointment == null )
        {
            // the appointment was deleted since the indexer action was recorded: nothing left to index
            LOGGER.debug( "Appointment {} not found, not indexed", nIdAppointment );
            return new ArrayList<>( 0 );
        }
        Form form = FormHome.findByPrimaryKey( appointment.getIdForm( ) );

        State appointmentState = null;
        if ( _stateServiceInstance != null && _stateServiceInstance.isResolvable( ) )
        {
            appointmentState = _stateServiceInstance.get( ).findByResource( appointment.getIdAppointment( ), Appointment.APPOINTMENT_RESOURCE_TYPE, form.getIdWorkflow( ) );
        }

        Document doc = getDocument( appointment, appointmentState, form.getIdCategory( ) );

        List<Document> listDocument = new ArrayList<>( 1 );
        listDocument.add( doc );
        return listDocument;
    }

    /**
     * Builds a document which will be used by Lucene during the indexing of this record
     * 
     * @param appointmentDTO
     *            the appointment object
     * @param form
     *            the form
     * @return a lucene document filled with the record data
     */
    private Document getDocument( AppointmentDTO appointmentDTO, State appointmentState, int idCategory )
    {
    	
    	 FieldType ftNotStored = new FieldType( StringField.TYPE_NOT_STORED );
         ftNotStored.setOmitNorms( false );
         ftNotStored.setTokenized( false );
        // make a new, empty document
        Document doc = new Document( );

        int nIdAppointment = appointmentDTO.getIdAppointment( );

        // --- document identifier
        doc.add( new Field( SearchItem.FIELD_UID, nIdAppointment + SUFIX_UID_APPOINTMENTS , ftNotStored ) );

        // --- form response identifier
        doc.add( new IntPoint( AppointmentSearchItem.FIELD_ID_APPOINTMENT, nIdAppointment ) );
        doc.add( new NumericDocValuesField( AppointmentSearchItem.FIELD_ID_APPOINTMENT, nIdAppointment ) );
        doc.add( new StoredField( AppointmentSearchItem.FIELD_ID_APPOINTMENT, nIdAppointment ) );

        // --- id form
        doc.add( new IntPoint( AppointmentSearchItem.FIELD_ID_FORM, appointmentDTO.getIdForm( ) ) );
        doc.add( new NumericDocValuesField( AppointmentSearchItem.FIELD_ID_FORM, appointmentDTO.getIdForm( ) ) );
        doc.add( new StoredField( AppointmentSearchItem.FIELD_ID_FORM, appointmentDTO.getIdForm( ) ) );

        // --- First name
        doc.add( new StringField( AppointmentSearchItem.FIELD_FIRST_NAME, appointmentDTO.getFirstName( ), Field.Store.YES ) );
        doc.add( new SortedDocValuesField( AppointmentSearchItem.FIELD_FIRST_NAME, new BytesRef( appointmentDTO.getFirstName( ) ) ) );

        doc.add( new StringField( AppointmentSearchItem.FIELD_FIRST_NAME_SEARCH, appointmentDTO.getFirstName( ).toLowerCase( ), Field.Store.YES ) );
        doc.add( new SortedDocValuesField( AppointmentSearchItem.FIELD_FIRST_NAME_SEARCH, new BytesRef( appointmentDTO.getFirstName( ).toLowerCase( ) ) ) );

        // --- Last name
        doc.add( new StringField( AppointmentSearchItem.FIELD_LAST_NAME, appointmentDTO.getLastName( ), Field.Store.YES ) );
        doc.add( new SortedDocValuesField( AppointmentSearchItem.FIELD_LAST_NAME, new BytesRef( appointmentDTO.getLastName( ) ) ) );

        doc.add( new StringField( AppointmentSearchItem.FIELD_LAST_NAME_SEARCH, appointmentDTO.getLastName( ).toLowerCase( ), Field.Store.YES ) );
        doc.add( new SortedDocValuesField( AppointmentSearchItem.FIELD_LAST_NAME_SEARCH, new BytesRef( appointmentDTO.getLastName( ).toLowerCase( ) ) ) );

        // --- Mail
        doc.add( new StringField( AppointmentSearchItem.FIELD_MAIL, appointmentDTO.getEmail( ), Field.Store.YES ) );
        doc.add( new SortedDocValuesField( AppointmentSearchItem.FIELD_MAIL, new BytesRef( appointmentDTO.getEmail( ) ) ) );

        doc.add( new StringField( AppointmentSearchItem.FIELD_MAIL_SEARCH, appointmentDTO.getEmail( ).toLowerCase( ), Field.Store.YES ) );
        doc.add( new SortedDocValuesField( AppointmentSearchItem.FIELD_MAIL_SEARCH, new BytesRef( appointmentDTO.getEmail( ).toLowerCase( ) ) ) );

        // --- Phone Number
        // A User's phone number can be null in DB, so we make sure this variable is always initialized with a value
        String phoneNumber = appointmentDTO.getPhoneNumber( ) != null ? appointmentDTO.getPhoneNumber( ) : "";
        doc.add( new StringField( AppointmentSearchItem.FIELD_PHONE_NUMBER, phoneNumber, Field.Store.YES ) );
        doc.add( new SortedDocValuesField( AppointmentSearchItem.FIELD_PHONE_NUMBER, new BytesRef( phoneNumber ) ) );

        // --- Starting date appointment
        Long longStartDate = Timestamp.valueOf( appointmentDTO.getStartingDateTime( ) ).getTime( );
        doc.add( new LongPoint( AppointmentSearchItem.FIELD_START_DATE, longStartDate ) );
        doc.add( new NumericDocValuesField( AppointmentSearchItem.FIELD_START_DATE, longStartDate ) );
        doc.add( new StoredField( AppointmentSearchItem.FIELD_START_DATE, longStartDate ) );

        // --- Ending date appointment
        Long longEndDate = Timestamp.valueOf( appointmentDTO.getEndingDateTime( ) ).getTime( );
        doc.add( new LongPoint( AppointmentSearchItem.FIELD_END_DATE, longEndDate ) );
        doc.add( new NumericDocValuesField( AppointmentSearchItem.FIELD_END_DATE, longEndDate ) );
        doc.add( new StoredField( AppointmentSearchItem.FIELD_END_DATE, longEndDate ) );

        // --- Admin user
        String admin = appointmentDTO.getAdminUser( );
        doc.add( new StringField( AppointmentSearchItem.FIELD_ADMIN, admin, Field.Store.YES ) );
        doc.add( new SortedDocValuesField( AppointmentSearchItem.FIELD_ADMIN, new BytesRef( admin ) ) );

        // --- Status
        String cancelled = String.valueOf( appointmentDTO.getIsCancelled( ) );
        doc.add( new StringField( AppointmentSearchItem.FIELD_CANCELLED, cancelled, Field.Store.YES ) );
        doc.add( new SortedDocValuesField( AppointmentSearchItem.FIELD_CANCELLED, new BytesRef( cancelled ) ) );

        // --- State
        if ( appointmentState != null )
        {
            // --- id form response workflow state
            int nIdWorkflowState = appointmentState.getId( );
            doc.add( new IntPoint( AppointmentSearchItem.FIELD_ID_WORKFLOW_STATE, nIdWorkflowState ) );
            doc.add( new NumericDocValuesField( AppointmentSearchItem.FIELD_ID_WORKFLOW_STATE, nIdWorkflowState ) );
            doc.add( new StoredField( AppointmentSearchItem.FIELD_ID_WORKFLOW_STATE, nIdWorkflowState ) );
        }

        // --- Nb Seats
        doc.add( new IntPoint( AppointmentSearchItem.FIELD_NB_SEATS, appointmentDTO.getNbBookedSeats( ) ) );
        doc.add( new NumericDocValuesField( AppointmentSearchItem.FIELD_NB_SEATS, appointmentDTO.getNbBookedSeats( ) ) );
        doc.add( new StoredField( AppointmentSearchItem.FIELD_NB_SEATS, appointmentDTO.getNbBookedSeats( ) ) );

        // --- Date appointment Taken
        Long longAppointmentTaken = Timestamp.valueOf( appointmentDTO.getDateAppointmentTaken( ) ).getTime( );
        doc.add( new LongPoint( AppointmentSearchItem.FIELD_DATE_APPOINTMENT_TAKEN, longAppointmentTaken ) );
        doc.add( new NumericDocValuesField( AppointmentSearchItem.FIELD_DATE_APPOINTMENT_TAKEN, longAppointmentTaken ) );
        doc.add( new StoredField( AppointmentSearchItem.FIELD_DATE_APPOINTMENT_TAKEN, longAppointmentTaken ) );

        // -- Category
        doc.add( new IntPoint( AppointmentSearchItem.FIELD_ID_CATEGORY, idCategory ) );
        doc.add( new NumericDocValuesField( AppointmentSearchItem.FIELD_ID_CATEGORY, idCategory ) );
        doc.add( new StoredField( AppointmentSearchItem.FIELD_ID_CATEGORY, idCategory ) );
        return doc;
    }

    private void deleteIndex( )
    {
        if ( _indexWriter == null || !_indexWriter.isOpen( ) )
        {
            initIndexing( true );
        }
        try
        {
            _indexWriter.deleteAll( );
        }
        catch( IOException e )
        {
            throw new UncheckedIOException( "The appointment index cannot be emptied", e );
        }
        endIndexing( );
    }

    /**
     * Init the indexing action
     * 
     * @param bCreate
     */
    private void initIndexing( boolean bCreate )
    {
        _indexWriter = _luceneAppointmentIndexFactory.getIndexWriter( bCreate );
    }

    /**
     * End the indexing action
     */
    private void endIndexing( )
    {
        if ( _indexWriter != null )
        {
            try
            {
                _indexWriter.commit( );
            }
            catch( IOException e )
            {
                throw new UncheckedIOException( "The changes of the appointment index cannot be committed", e );
            }
        }
    }

    /**
     * Drop the current index writer without committing it, so that the next indexing opens a new one
     */
    private void resetIndexWriter( )
    {
        IndexWriter indexWriter = _indexWriter;
        _indexWriter = null;
        if ( indexWriter != null && indexWriter.isOpen( ) )
        {
            try
            {
                indexWriter.rollback( );
            }
            catch( IOException | RuntimeException e )
            {
                LOGGER.error( "Unable to close the appointment index writer", e );
            }
        }
    }

    /**
     * Indexing task. The thread that starts it has set the running flag, which the task resets at its end. Any error is
     * logged, never thrown.
     */
    class IndexerRunnable implements Runnable
    {
        private final boolean _bFullIndex;
        private int _nPendingActions;
        /** true while the index is emptied and filled again: it is incomplete if it stops there */
        private boolean _bRebuilding;

        /**
         * @param bFullIndex
         *            true to rebuild the whole index from all the appointments, then process the queued actions; false
         *            to process the queued actions only
         */
        IndexerRunnable( boolean bFullIndex )
        {
            _bFullIndex = bFullIndex;
        }

        @Override
        public void run( )
        {
            try
            {
                if ( _bFullIndex )
                {
                    // read before emptying the index: a database failure leaves the current index as it is
                    List<Integer> listAppointmentId = findAllAppointmentIds( );
                    _bRebuilding = true;
                    deleteIndex( );
                    processIdList( listAppointmentId );
                    _bRebuilding = false;
                }
                while ( _bIndexToLunch.compareAndSet( true, false ) )
                {
                    processIndexing( );
                }
                long lFailures = RUN_ERRORS.end( KEY_RUN );
                if ( lFailures > 0 )
                {
                    LOGGER.info( "The appointments are indexed again after {} failed indexing(s) on this instance", lFailures );
                }
            }
            catch( Exception e )
            {
                // the index writer may be unusable (write lock replaced, writer closed): drop it so that the next
                // indexing opens a new one
                String strState = _bRebuilding ? "the index is incomplete until the next full indexing"
                        : ( _nPendingActions > 0 ? _nPendingActions + " change(s)" : "the changes" )
                                + " stay in the queue, they are tried again at the next change of an appointment or at the next full indexing";
                RUN_ERRORS.error( KEY_RUN, "Unable to index the appointments: " + strState, e );
                resetIndexWriter( );
            }
            finally
            {
                long lNotIndexed = DOCUMENT_ERRORS.end( KEY_DOCUMENT );
                if ( lNotIndexed > 0 )
                {
                    LOGGER.error( "{} appointment(s) not indexed during this indexing", lNotIndexed );
                }
                _bIndexIsRunning.set( false );
            }
            // an action queued after the last check of the loop and before the reset above found the indexer running and
            // started nothing: start again for it
            if ( _bIndexToLunch.get( ) && _bIndexIsRunning.compareAndSet( false, true ) )
            {
                new Thread( new IndexerRunnable( false ) ).start( );
            }
        }

        private void processIndexing( )
        {
            synchronized( LOCK )
            {
                initIndexing( false );

                Set<Integer> listIdsToAdd = new HashSet<>( );
                Set<Integer> listIdsToDelete = new HashSet<>( );
                List<Integer> listActionIds = new ArrayList<>( );

                // The document of a created appointment is removed first as well: it is already there when an earlier indexing failed after it
                for ( int nIdTask : new int [ ] { IndexerAction.TASK_DELETE, IndexerAction.TASK_MODIFY, IndexerAction.TASK_CREATE } )
                {
                    for ( AppointmentIndexerAction action : AppointmentIndexerActionHome.getListByTask( nIdTask ) )
                    {
                        listActionIds.add( action.getIdAction( ) );
                        listIdsToDelete.add( action.getIdAppointment( ) );
                        if ( nIdTask != IndexerAction.TASK_DELETE )
                        {
                            listIdsToAdd.add( action.getIdAppointment( ) );
                        }
                    }
                }
                _nPendingActions = listActionIds.size( );

                List<Query> queryList = new ArrayList<>( TAILLE_LOT );
                for ( Integer nIdAppointment : listIdsToDelete )
                {
                    queryList.add( IntPoint.newExactQuery( AppointmentSearchItem.FIELD_ID_APPOINTMENT, nIdAppointment ) );
                    if ( queryList.size( ) == TAILLE_LOT )
                    {
                        deleteDocument( queryList );
                        queryList.clear( );
                    }
                }
                deleteDocument( queryList );
                queryList.clear( );

                processIdList( listIdsToAdd );

                endIndexing( );

                // only now that the index is written; an action queued meanwhile is not in the list
                listActionIds.forEach( AppointmentIndexerActionHome::remove );
                _nPendingActions = 0;
            }
        }

        private void processIdList( Collection<Integer> idList )
        {
            List<Integer> partialIdList = new ArrayList<>( TAILLE_LOT );
            for ( Integer nIdAppointment : idList )
            {
                partialIdList.add( nIdAppointment );
                if ( partialIdList.size( ) == TAILLE_LOT )
                {
                    AppointmentFilterDTO filter = new AppointmentFilterDTO( );
                    filter.setListIdAppointment( partialIdList );

                    List<AppointmentDTO> appointmentList = AppointmentService.findListAppointmentsDTOByFilter( filter );
                    indexAppointmentList( appointmentList );
                    partialIdList.clear( );
                    appointmentList.clear( );
                }
            }
            if ( CollectionUtils.isNotEmpty( partialIdList ) )
            {
                AppointmentFilterDTO filter = new AppointmentFilterDTO( );
                filter.setListIdAppointment( partialIdList );

                List<AppointmentDTO> appointmentList = AppointmentService.findListAppointmentsDTOByFilter( filter );
                indexAppointmentList( appointmentList );
                partialIdList.clear( );
                appointmentList.clear( );
            }
        }

        /**
         * {@inheritDoc}
         */
        private void indexAppointmentList( List<AppointmentDTO> listAppointment )
        {
            if ( _indexWriter == null || !_indexWriter.isOpen( ) )
            {
                initIndexing( true );
            }

            Map<Integer, Form> mapForms = FormHome.findAllForms( ).stream( ).collect( Collectors.toMap( Form::getIdForm, Function.identity( ) ) );
            List<Document> documentList = new ArrayList<>( );

            for ( AppointmentDTO appointment : listAppointment )
            {
                if ( appointment.getIdUser( ) > 0 )
                {
                    User user = UserHome.findByPrimaryKey( appointment.getIdUser( ) );
                    appointment.setUser( user );
                }

                // checked here: an error on one appointment must not keep the whole queue waiting, an error of the database must
                Form form = CollectionUtils.isEmpty( appointment.getSlot( ) ) ? null : mapForms.get( appointment.getSlot( ).get( 0 ).getIdForm( ) );
                if ( form == null )
                {
                    DOCUMENT_ERRORS.errorWithoutException( KEY_DOCUMENT, "The appointment " + appointment.getIdAppointment( )
                            + " has no slot or no form: it is not in the index" );
                    continue;
                }

                State appointmentState = null;
                if ( _stateServiceInstance != null && _stateServiceInstance.isResolvable( ) )
                {
                    appointmentState = _stateServiceInstance.get( ).findByResource( appointment.getIdAppointment( ), Appointment.APPOINTMENT_RESOURCE_TYPE,
                            form.getIdWorkflow( ) );
                }
                Document doc = null;
                try
                {
                    doc = getDocument( appointment, appointmentState, form.getIdCategory( ) );
                }
                catch( Exception e )
                {
                    DOCUMENT_ERRORS.errorWithoutMessages( KEY_DOCUMENT, "The appointment " + appointment.getIdAppointment( ) + " cannot be indexed: it is not in the index until its next change or the next full indexing", e );
                }

                if ( doc != null )
                {
                    documentList.add( doc );
                }
            }
            addDocuments( documentList );
            endIndexing( );
        }

        private void addDocuments( List<Document> documentList )
        {
            try
            {
                _indexWriter.addDocuments( documentList );
            }
            catch( IOException e )
            {
                throw new UncheckedIOException( "The appointments cannot be added to the index", e );
            }
            documentList.clear( );
        }

        private void deleteDocument( List<Query> luceneQueryList )
        {
            try
            {
                _indexWriter.deleteDocuments( luceneQueryList.toArray( new Query [ luceneQueryList.size( )] ) );
            }
            catch( IOException e )
            {
                throw new UncheckedIOException( "The appointments cannot be removed from the index", e );
            }
        }
    }
}
