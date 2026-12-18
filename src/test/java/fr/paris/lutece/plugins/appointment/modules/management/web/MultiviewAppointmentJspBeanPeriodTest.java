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
package fr.paris.lutece.plugins.appointment.modules.management.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.Set;

import org.jboss.weld.proxy.WeldClientProxy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import fr.paris.lutece.plugins.appointment.modules.management.business.search.MultiviewFilter;
import fr.paris.lutece.portal.business.user.AdminUser;
import fr.paris.lutece.portal.service.i18n.I18nService;
import fr.paris.lutece.portal.util.mvc.admin.MVCAdminJspBean;
import fr.paris.lutece.portal.util.mvc.binding.ParamError;
import fr.paris.lutece.portal.util.mvc.utils.MVCUtils;
import fr.paris.lutece.portal.web.cdi.mvc.Models;
import fr.paris.lutece.test.AdminUserUtils;
import fr.paris.lutece.test.LuteceTestCase;
import fr.paris.lutece.test.mocks.MockHttpServletRequest;
import fr.paris.lutece.test.mocks.MockHttpServletResponse;
import fr.paris.lutece.util.html.exception.LuteceFreemarkerException;
import jakarta.enterprise.inject.spi.CDI;

/**
 * Period filter of the multiview: a malformed date or hour is refused with an error message and is not kept in the session filter
 */
public class MultiviewAppointmentJspBeanPeriodTest extends LuteceTestCase
{
    private static final String RIGHT_MULTIVIEW = "MULTIVIEW_APPOINTMENT";
    private static final String MESSAGE_INVALID_STARTING_TIME = "module.appointment.management.multiview.errorInvalidStartingTime";
    private static final String MESSAGE_INVALID_ENDING_TIME = "module.appointment.management.multiview.errorInvalidEndingTime";
    private static final String MESSAGE_INVALID_STARTING_DATE = "module.appointment.management.multiview.errorInvalidStartingDate";
    private static final String MESSAGE_INVALID_ENDING_DATE = "module.appointment.management.multiview.errorInvalidEndingDate";

    private MultiviewAppointmentJspBean _bean;

    @BeforeEach
    public void resetFilter( ) throws Exception
    {
        _bean = CDI.current( ).select( MultiviewAppointmentJspBean.class ).get( );
        // The bean takes the user and its locale from the request
        request( );
        setFilter( null );
    }

    private MockHttpServletRequest request( String... parameters ) throws Exception
    {
        MockHttpServletRequest request = new MockHttpServletRequest( );
        AdminUserUtils.registerAdminUserWithRight( request, new AdminUser( ), RIGHT_MULTIVIEW );
        for ( int i = 0; i < parameters.length; i += 2 )
        {
            request.addParameter( parameters [i], parameters [i + 1] );
        }
        _bean.init( request, RIGHT_MULTIVIEW );
        Field fieldResponse = MVCAdminJspBean.class.getDeclaredField( "_response" );
        fieldResponse.setAccessible( true );
        fieldResponse.set( contextualInstance( ), new MockHttpServletResponse( ) );
        return request;
    }

    private Object contextualInstance( )
    {
        return ( _bean instanceof WeldClientProxy ) ? ( (WeldClientProxy) _bean ).getMetadata( ).getContextualInstance( ) : _bean;
    }

    private Field filterField( ) throws Exception
    {
        Field field = MultiviewAppointmentJspBean.class.getDeclaredField( "_filter" );
        field.setAccessible( true );
        return field;
    }

    private MultiviewFilter getFilter( ) throws Exception
    {
        return (MultiviewFilter) filterField( ).get( contextualInstance( ) );
    }

    private void setFilter( MultiviewFilter filter ) throws Exception
    {
        filterField( ).set( contextualInstance( ), filter );
    }

    /**
     * A day of December 2026 in the date format of the date picker (the short date format of the locale)
     */
    private String date( int nDay )
    {
        return new SimpleDateFormat( I18nService.getDateFormatShortPattern( _bean.getLocale( ) ) ).format( java.sql.Date.valueOf( LocalDate.of( 2026, 12, nDay ) ) );
    }

    private String message( String strKey )
    {
        String strMessage = I18nService.getLocalizedString( strKey, _bean.getLocale( ) );
        assertFalse( strMessage == null || strMessage.isEmpty( ) || strMessage.equals( strKey ), "Missing message " + strKey );
        return strMessage;
    }

    /**
     * Display the multiview and return the error messages added to the model. The page itself needs the admin macros, which the tests do not
     * load: its rendering may fail afterwards, only the filter and the messages matter here.
     */
    private Set<String> search( String... parameters ) throws Exception
    {
        MockHttpServletRequest request = request( parameters );
        Models models = CDI.current( ).select( Models.class ).get( );
        models.put( MVCUtils.MARK_ERRORS, new LinkedHashSet<>( ) );
        try
        {
            _bean.getMultiviewAppointments( request );
        }
        catch( LuteceFreemarkerException e )
        {
            // The admin macros are not loaded by the tests
        }
        Set<String> setErrors = new LinkedHashSet<>( );
        Set<?> errors = models.get( MVCUtils.MARK_ERRORS, Set.class );
        if ( errors != null )
        {
            for ( Object error : errors )
            {
                setErrors.add( ( (ParamError) error ).getMessage( ) );
            }
        }
        return setErrors;
    }

    /**
     * A malformed starting hour is refused, and the next visit of the page shows the list
     */
    @Test
    public void testMalformedStartingHourIsRefused( ) throws Exception
    {
        Set<String> errors = search( "Search", "", "startingDateOfSearch", date( 18 ), "startingTimeOfSearch", "9h00" );

        assertTrue( errors.contains( message( MESSAGE_INVALID_STARTING_TIME ) ), "No error message on the starting hour: " + errors );
        assertNotNull( getFilter( ) );
        assertNull( getFilter( ).getStartingTimeOfSearch( ), "The malformed hour is kept in the session filter" );
        assertNull( getFilter( ).getStartingDateOfSearch( ), "The refused filter is kept in the session" );

        // Next visit of the menu
        assertTrue( search( ).isEmpty( ) );
    }

    /**
     * A malformed ending hour is refused
     */
    @Test
    public void testMalformedEndingHourIsRefused( ) throws Exception
    {
        Set<String> errors = search( "Search", "", "endingDateOfSearch", date( 18 ), "endingTimeOfSearch", "18h30" );

        assertTrue( errors.contains( message( MESSAGE_INVALID_ENDING_TIME ) ), "No error message on the ending hour: " + errors );
        assertNull( getFilter( ).getEndingTimeOfSearch( ) );
        assertNull( getFilter( ).getEndingDateOfSearch( ) );
    }

    /**
     * A malformed date is refused
     */
    @Test
    public void testMalformedDatesAreRefused( ) throws Exception
    {
        Set<String> errors = search( "Search", "", "startingDateOfSearch", "2026-12-45", "endingDateOfSearch", "x9" );

        assertTrue( errors.contains( message( MESSAGE_INVALID_STARTING_DATE ) ), "No error message on the starting date: " + errors );
        assertTrue( errors.contains( message( MESSAGE_INVALID_ENDING_DATE ) ), "No error message on the ending date: " + errors );
        assertNull( getFilter( ).getStartingDateOfSearch( ) );
        assertNull( getFilter( ).getEndingDateOfSearch( ) );
    }

    /**
     * A refused search leaves the previous filter of the session unchanged
     */
    @Test
    public void testRefusedSearchKeepsThePreviousFilter( ) throws Exception
    {
        assertTrue( search( "Search", "", "lastName", "Dupont", "startingDateOfSearch", date( 18 ), "startingTimeOfSearch", "09:00" ).isEmpty( ) );
        assertFalse( search( "Search", "", "lastName", "Durand", "startingDateOfSearch", date( 19 ), "startingTimeOfSearch", "9h00" ).isEmpty( ) );

        MultiviewFilter filter = getFilter( );
        assertEquals( "Dupont", filter.getLastName( ) );
        assertEquals( "2026-12-18", filter.getStartingDateOfSearch( ).toString( ) );
        assertEquals( "09:00", filter.getStartingTimeOfSearch( ) );
    }

    /**
     * Valid dates and hours, or none, are stored in the session filter without any error
     */
    @Test
    public void testValidPeriodIsStored( ) throws Exception
    {
        Set<String> errors = search( "Search", "", "startingDateOfSearch", date( 18 ), "startingTimeOfSearch", "09:00", "endingDateOfSearch",
                date( 19 ), "endingTimeOfSearch", "18:30:00" );

        assertTrue( errors.isEmpty( ), "Unexpected errors: " + errors );
        assertEquals( "09:00", getFilter( ).getStartingTimeOfSearch( ) );
        assertEquals( "18:30:00", getFilter( ).getEndingTimeOfSearch( ) );
        assertEquals( "2026-12-19", getFilter( ).getEndingDateOfSearch( ).toString( ) );

        errors = search( "Search", "", "startingDateOfSearch", "", "startingTimeOfSearch", "", "endingDateOfSearch", "", "endingTimeOfSearch", "" );
        assertTrue( errors.isEmpty( ), "Unexpected errors: " + errors );
        assertNull( getFilter( ).getStartingDateOfSearch( ) );
    }

    /**
     * A malformed hour stored in the session filter before the fix does not break the page any more
     */
    @Test
    public void testMalformedHourAlreadyInSessionIsIgnored( ) throws Exception
    {
        MultiviewFilter filter = new MultiviewFilter( );
        filter.setStartingDateOfSearch( java.sql.Date.valueOf( LocalDate.of( 2026, 12, 18 ) ) );
        filter.setStartingTimeOfSearch( "9h00" );
        filter.setEndingDateOfSearch( java.sql.Date.valueOf( LocalDate.of( 2026, 12, 19 ) ) );
        filter.setEndingTimeOfSearch( "18h30" );
        setFilter( filter );

        assertTrue( search( ).isEmpty( ) );
        assertEquals( "9h00", getFilter( ).getStartingTimeOfSearch( ) );
    }
}
