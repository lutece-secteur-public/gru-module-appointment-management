/*
 * Copyright (c) 2002-2026, City of Paris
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
package fr.paris.lutece.plugins.appointment.modules.management.service.search;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.IntPoint;
import org.apache.lucene.document.LongPoint;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import fr.paris.lutece.plugins.appointment.modules.management.business.search.AppointmentSearchItem;
import fr.paris.lutece.plugins.appointment.modules.management.business.search.MultiviewFilter;
import fr.paris.lutece.plugins.appointment.modules.management.service.indexer.LuceneAppointmentIndexFactory;

/**
 * Period and form filters of the multiview search: an hour that is not HH:mm, stored in the session filter by an earlier request, is ignored
 */
public class AppointmentSearchEngineTest
{
    private static final int ID_FORM = 4242;
    private static final LocalDate DAY = LocalDate.of( 2026, 12, 18 );

    @TempDir
    Path _indexPath;
    private AppointmentSearchEngine _engine;

    /**
     * Index factory reading a temporary directory
     */
    private static class TestIndexFactory extends LuceneAppointmentIndexFactory
    {
        private final Path _path;

        TestIndexFactory( Path path )
        {
            _path = path;
        }

        @Override
        public Directory getDirectory( ) throws IOException
        {
            return FSDirectory.open( _path );
        }
    }

    @BeforeEach
    public void setUpIndex( ) throws Exception
    {
        // One appointment on DAY at 08:00
        try ( Directory directory = FSDirectory.open( _indexPath ) ;
                IndexWriter writer = new IndexWriter( directory, new IndexWriterConfig( new StandardAnalyzer( ) ) ) )
        {
            Document doc = new Document( );
            doc.add( new IntPoint( AppointmentSearchItem.FIELD_ID_FORM, ID_FORM ) );
            doc.add( new LongPoint( AppointmentSearchItem.FIELD_START_DATE, Timestamp.valueOf( DAY.atTime( 8, 0 ) ).getTime( ) ) );
            writer.addDocument( doc );
            writer.commit( );
        }
        _engine = new AppointmentSearchEngine( );
        Field field = AppointmentSearchEngine.class.getDeclaredField( "_indexFactory" );
        field.setAccessible( true );
        field.set( _engine, new TestIndexFactory( _indexPath ) );
    }

    private int count( String strStartingTime, String strEndingTime )
    {
        MultiviewFilter filter = new MultiviewFilter( );
        List<Integer> listIdForm = new ArrayList<>( );
        listIdForm.add( ID_FORM );
        filter.setIdFormList( listIdForm );
        filter.setStartingDateOfSearch( Date.valueOf( DAY ) );
        filter.setStartingTimeOfSearch( strStartingTime );
        filter.setEndingDateOfSearch( Date.valueOf( DAY ) );
        filter.setEndingTimeOfSearch( strEndingTime );

        // Start after the last hit: only the number of hits is computed
        return _engine.getSearchResult( new ArrayList<>( ), filter, Integer.MAX_VALUE - 1, 1, null );
    }

    /**
     * A valid hour still filters the period
     */
    @Test
    public void testValidHoursFilter( )
    {
        assertEquals( 1, count( "07:30", "08:30" ) );
        assertEquals( 0, count( "09:00", null ) );
        assertEquals( 0, count( null, "07:00" ) );
    }

    /**
     * A malformed starting hour is ignored: the period starts at the beginning of the day
     */
    @Test
    public void testMalformedStartingHourIsIgnored( )
    {
        assertEquals( 1, count( "9h00", null ) );
    }

    /**
     * A malformed ending hour is ignored: the period ends at the end of the day
     */
    @Test
    public void testMalformedEndingHourIsIgnored( )
    {
        assertEquals( 1, count( null, "7h00" ) );
        assertEquals( 1, count( "<script>", "25:99" ) );
    }

    private int count( List<Integer> listIdForm, int nIdForm )
    {
        MultiviewFilter filter = new MultiviewFilter( );
        filter.setIdFormList( listIdForm );
        filter.setIdForm( nIdForm );
        return _engine.getSearchResult( new ArrayList<>( ), filter, Integer.MAX_VALUE - 1, 1, null );
    }

    /**
     * The selected form narrows the list of the forms of the user, it does not replace it
     */
    @Test
    public void testSelectedFormNarrowsTheFormsOfTheUser( )
    {
        assertEquals( 1, count( List.of( -1, ID_FORM ), ID_FORM ) );
        assertEquals( 1, count( List.of( -1, ID_FORM ), -1 ) );
        assertEquals( 0, count( List.of( -1, ID_FORM ), ID_FORM + 1 ) );
        assertEquals( 0, count( List.of( -1, ID_FORM + 1 ), ID_FORM ) );
        assertEquals( 0, count( List.of( -1 ), ID_FORM ) );
        assertEquals( 0, count( null, ID_FORM ) );
    }
}
