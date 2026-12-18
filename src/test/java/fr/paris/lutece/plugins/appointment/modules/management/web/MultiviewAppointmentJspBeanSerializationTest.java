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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;

import org.jboss.weld.proxy.WeldClientProxy;
import org.junit.jupiter.api.Test;

import fr.paris.lutece.plugins.appointment.modules.management.business.search.MultiviewFilter;
import fr.paris.lutece.plugins.appointment.modules.management.service.search.AppointmentSortConfig;
import fr.paris.lutece.portal.business.user.AdminUser;
import fr.paris.lutece.portal.web.constants.Parameters;
import fr.paris.lutece.test.AdminUserUtils;
import fr.paris.lutece.test.LuteceTestCase;
import fr.paris.lutece.test.mocks.MockHttpServletRequest;
import jakarta.enterprise.inject.spi.CDI;

/**
 * The multiview bean is session scoped: with a shared session (several instances), the container serializes it with its state (sort, filter,
 * paginator)
 */
public class MultiviewAppointmentJspBeanSerializationTest extends LuteceTestCase
{
    private static final String RIGHT_MULTIVIEW = "MULTIVIEW_APPOINTMENT";

    private static Object field( Object bean, String strName ) throws Exception
    {
        Field field = MultiviewAppointmentJspBean.class.getDeclaredField( strName );
        field.setAccessible( true );
        return field.get( bean );
    }

    private static void setField( Object bean, String strName, Object value ) throws Exception
    {
        Field field = MultiviewAppointmentJspBean.class.getDeclaredField( strName );
        field.setAccessible( true );
        field.set( bean, value );
    }

    /**
     * Serialize and deserialize the bean with a sort, a filter and a page index, as a shared session store does
     */
    @Test
    public void testBeanWithSortAndFilterIsSerializable( ) throws Exception
    {
        MultiviewAppointmentJspBean bean = CDI.current( ).select( MultiviewAppointmentJspBean.class ).get( );
        Object instance = ( bean instanceof WeldClientProxy ) ? ( (WeldClientProxy) bean ).getMetadata( ).getContextualInstance( ) : bean;

        // State of the multiview after a sorted search on the second page
        MockHttpServletRequest request = new MockHttpServletRequest( );
        AdminUserUtils.registerAdminUserWithRight( request, new AdminUser( ), RIGHT_MULTIVIEW );
        request.addParameter( Parameters.SORTED_ATTRIBUTE_NAME, "last_name" );
        request.addParameter( Parameters.SORTED_ASC, "true" );
        request.addParameter( "page_index", "2" );
        bean.init( request, RIGHT_MULTIVIEW );
        Method method = MultiviewAppointmentJspBean.class.getDeclaredMethod( "initiatePaginatorProperties", jakarta.servlet.http.HttpServletRequest.class );
        method.setAccessible( true );
        method.invoke( instance, request );

        MultiviewFilter filter = new MultiviewFilter( );
        filter.setIdCategory( 3 );
        filter.setIdFormList( Arrays.asList( 1, 2 ) );
        filter.setLastName( "Durand" );
        filter.setStartingDateOfSearch( java.sql.Date.valueOf( "2026-12-18" ) );
        filter.setStartingTimeOfSearch( "09:00" );
        setField( instance, "_filter", filter );
        assertNotNull( field( instance, "_sortConfig" ) );

        ByteArrayOutputStream bytes = new ByteArrayOutputStream( );
        try ( ObjectOutputStream out = new ObjectOutputStream( bytes ) )
        {
            out.writeObject( instance );
        }
        Object copy;
        try ( ObjectInputStream in = new ObjectInputStream( new ByteArrayInputStream( bytes.toByteArray( ) ) ) )
        {
            copy = in.readObject( );
        }

        AppointmentSortConfig sortConfig = (AppointmentSortConfig) field( copy, "_sortConfig" );
        assertEquals( "last_name", sortConfig.getSortAttributeName( ) );
        assertFalse( sortConfig.isDescSort( ) );
        assertEquals( "2", field( copy, "_strCurrentPageIndex" ) );
        assertEquals( field( instance, "_nItemsPerPage" ), field( copy, "_nItemsPerPage" ) );
        MultiviewFilter filterCopy = (MultiviewFilter) field( copy, "_filter" );
        assertEquals( 3, filterCopy.getIdCategory( ) );
        assertEquals( Arrays.asList( 1, 2 ), filterCopy.getIdFormList( ) );
        assertEquals( "Durand", filterCopy.getLastName( ) );
        assertEquals( java.sql.Date.valueOf( "2026-12-18" ), filterCopy.getStartingDateOfSearch( ) );
        assertEquals( "09:00", filterCopy.getStartingTimeOfSearch( ) );
    }
}
