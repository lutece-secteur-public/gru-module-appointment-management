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
package fr.paris.lutece.plugins.appointment.modules.management.service.search;

import java.io.IOException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.apache.commons.lang3.StringUtils;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.IntPoint;
import org.apache.lucene.document.LongPoint;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.Sort;
import org.apache.lucene.search.SortField;
import org.apache.lucene.search.SortedNumericSortField;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.search.WildcardQuery;
import org.apache.lucene.store.Directory;

import fr.paris.lutece.plugins.appointment.modules.management.business.search.AppointmentSearchItem;
import fr.paris.lutece.plugins.appointment.modules.management.business.search.MultiviewFilter;
import fr.paris.lutece.plugins.appointment.modules.management.service.indexer.LuceneAppointmentIndexFactory;
import fr.paris.lutece.portal.service.search.LuceneSearchEngine;
import fr.paris.lutece.portal.service.util.RepeatedErrorLog;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

@ApplicationScoped
public class AppointmentSearchEngine implements IAppointmentSearchEngine
{
    private static final Logger LOGGER = LogManager.getLogger( );
    private static final RepeatedErrorLog SEARCH_ERRORS = new RepeatedErrorLog( LOGGER );
    private static final String KEY_SEARCH = "search";

    @Inject
    private LuceneAppointmentIndexFactory _indexFactory;

    @Override
    public int getSearchResult( List<AppointmentSearchItem> result, MultiviewFilter filter, int nStartIndex, int nPageSize, AppointmentSortConfig sortConfig )
    {
        int nbResults = 0;
        Query query = createQuery( filter );
        Sort sort = buildLuceneSort( sortConfig );

        try ( Directory directory = _indexFactory.getDirectory( ) ; IndexReader ir = DirectoryReader.open( directory ) ; )
        {
            IndexSearcher searcher = new IndexSearcher( ir );
            TopDocs topDocs = null;
            // Get results documents
            if ( sort != null )
            {
                topDocs = searcher.search( query, LuceneSearchEngine.MAX_RESPONSES, sort );
            }
            else
            {
                topDocs = searcher.search( query, LuceneSearchEngine.MAX_RESPONSES );
            }

            ScoreDoc [ ] hits = topDocs.scoreDocs;
            nbResults = hits.length;
            int nMaxIndex = hits.length;
            if ( nPageSize > 0 )
            {
                nMaxIndex = Math.min( nStartIndex + nPageSize, hits.length );
            }

            for ( int i = nStartIndex; i < nMaxIndex; i++ )
            {
                Document document = searcher.doc( hits [i].doc );
                result.add( new AppointmentSearchItem( document ) );
            }
            long lFailures = SEARCH_ERRORS.end( KEY_SEARCH );
            if ( lFailures > 0 )
            {
                LOGGER.info( "The appointment index is searched again after {} failure(s) on this instance", lFailures );
            }
        }
        catch( IOException e )
        {
            SEARCH_ERRORS.error( KEY_SEARCH, "The appointment index cannot be searched, no result is given", e );
        }
        return nbResults;
    }

    private Query createQuery( MultiviewFilter filter )
    {
        BooleanQuery.Builder builder = new BooleanQuery.Builder( );
        if ( filter.getIdCategory( ) > 0 )
        {
            Query query = IntPoint.newExactQuery( AppointmentSearchItem.FIELD_ID_CATEGORY, filter.getIdCategory( ) );
            builder.add( query, BooleanClause.Occur.MUST );
        }
        // The list of the forms of the user always applies, the selected form only narrows it
        List<Integer> listIdForm = filter.getIdFormList( ) != null ? filter.getIdFormList( ) : List.of( );
        builder.add( IntPoint.newSetQuery( AppointmentSearchItem.FIELD_ID_FORM, listIdForm ), BooleanClause.Occur.MUST );
        if ( filter.getIdForm( ) > 0 )
        {
            Query query = IntPoint.newExactQuery( AppointmentSearchItem.FIELD_ID_FORM, filter.getIdForm( ) );
            builder.add( query, BooleanClause.Occur.MUST );
        }
        if ( StringUtils.isNotEmpty( filter.getFirstName( ) ) )
        {
            Query query = new WildcardQuery( new Term( AppointmentSearchItem.FIELD_FIRST_NAME_SEARCH,
                    WildcardQuery.WILDCARD_STRING + filter.getFirstName( ).toLowerCase( ) + WildcardQuery.WILDCARD_STRING ) );
            builder.add( query, BooleanClause.Occur.MUST );
        }
        if ( StringUtils.isNotEmpty( filter.getLastName( ) ) )
        {
            Query query = new WildcardQuery( new Term( AppointmentSearchItem.FIELD_LAST_NAME_SEARCH,
                    WildcardQuery.WILDCARD_STRING + filter.getLastName( ).toLowerCase( ) + WildcardQuery.WILDCARD_STRING ) );
            builder.add( query, BooleanClause.Occur.MUST );
        }
        if ( StringUtils.isNotEmpty( filter.getEmail( ) ) )
        {
            Query query = new WildcardQuery( new Term( AppointmentSearchItem.FIELD_MAIL_SEARCH,
                    WildcardQuery.WILDCARD_STRING + filter.getEmail( ).toLowerCase( ) + WildcardQuery.WILDCARD_STRING ) );
            builder.add( query, BooleanClause.Occur.MUST );
        }
        if ( StringUtils.isNotEmpty( filter.getPhoneNumber( ) ) )
        {
            Query query = new WildcardQuery( new Term( AppointmentSearchItem.FIELD_PHONE_NUMBER,
                    WildcardQuery.WILDCARD_STRING + filter.getPhoneNumber( ).toLowerCase( ) + WildcardQuery.WILDCARD_STRING ) );
            builder.add( query, BooleanClause.Occur.MUST );
        }
        builder.add( createDateRangeQuery( filter ), BooleanClause.Occur.MUST );
        if ( filter.getStatus( ) != -1 )
        {
            Query query = new TermQuery( new Term( AppointmentSearchItem.FIELD_CANCELLED, String.valueOf( filter.getStatus( ) == 1 ) ) );
            builder.add( query, BooleanClause.Occur.MUST );
        }

        return builder.build( );
    }

    /**
     * Parse an hour of the period of the search (HH:mm, or HH:mm:ss)
     * 
     * @param strTime
     *            The hour
     * @return the hour, or null if it is empty or malformed
     */
    public static LocalTime parseTime( String strTime )
    {
        if ( StringUtils.isBlank( strTime ) )
        {
            return null;
        }
        try
        {
            return LocalTime.parse( strTime.trim( ) );
        }
        catch( DateTimeParseException e )
        {
            LOGGER.debug( "Malformed hour ignored in the appointment search filter" );
            return null;
        }
    }

    private Query createDateRangeQuery( MultiviewFilter filter )
    {
        Query query = null;
        Timestamp startingTimestamp = null;
        if ( filter.getStartingDateOfSearch( ) != null )
        {
            LocalDate startingDate = filter.getStartingDateOfSearch( ).toLocalDate( );
            // A malformed hour (stored in the session filter by an earlier request) is ignored
            LocalTime startingTime = parseTime( filter.getStartingTimeOfSearch( ) );
            if ( startingTime != null )
            {
                startingTimestamp = Timestamp.valueOf( startingDate.atTime( startingTime ) );
            }
            else
            {
                startingTimestamp = Timestamp.valueOf( startingDate.atStartOfDay( ) );
            }
        }
        Timestamp endingTimestamp = null;
        if ( filter.getEndingDateOfSearch( ) != null )
        {
            LocalDate startingDate = filter.getEndingDateOfSearch( ).toLocalDate( );
            LocalTime endingTime = parseTime( filter.getEndingTimeOfSearch( ) );
            if ( endingTime != null )
            {
                endingTimestamp = Timestamp.valueOf( startingDate.atTime( endingTime ) );
            }
            else
            {
                endingTimestamp = Timestamp.valueOf( startingDate.atTime( LocalTime.MAX ) );
            }
        }
        if ( startingTimestamp != null && endingTimestamp != null )
        {
            query = LongPoint.newRangeQuery( AppointmentSearchItem.FIELD_START_DATE, startingTimestamp.getTime( ), endingTimestamp.getTime( ) );
        }
        else
            if ( startingTimestamp != null )
            {
                query = LongPoint.newRangeQuery( AppointmentSearchItem.FIELD_START_DATE, startingTimestamp.getTime( ), Long.MAX_VALUE );
            }
            else
                if ( endingTimestamp != null )
                {
                    query = LongPoint.newRangeQuery( AppointmentSearchItem.FIELD_START_DATE, Long.MIN_VALUE, endingTimestamp.getTime( ) );
                }
                else
                {
                    query = LongPoint.newRangeQuery( AppointmentSearchItem.FIELD_START_DATE, Long.MIN_VALUE, Long.MAX_VALUE );
                }
        return query;
    }

    /**
     * Build the Lucene Sort obj
     * 
     * @param sortConfig
     *            The sort config
     * @return the Lucene Sort obj
     */
    private Sort buildLuceneSort( AppointmentSortConfig sortConfig )
    {
        if ( sortConfig != null )
        {
            String strAttributeName = sortConfig.getSortAttributeName( );
            if ( strAttributeName != null )
            {
                if ( strAttributeName.endsWith( AppointmentSearchItem.FIELD_DATE_SUFFIX ) )
                {
                    return new Sort( new SortedNumericSortField( sortConfig.getSortAttributeName( ), SortField.Type.LONG, sortConfig.isDescSort( ) ) );
                }
                if ( strAttributeName.endsWith( AppointmentSearchItem.FIELD_INT_SUFFIX ) )
                {
                    return new Sort( new SortedNumericSortField( sortConfig.getSortAttributeName( ), SortField.Type.LONG, sortConfig.isDescSort( ) ) );

                }
                return new Sort( new SortField( sortConfig.getSortAttributeName( ), SortField.Type.STRING, sortConfig.isDescSort( ) ) );
            }
        }

        return null;
    }
}
