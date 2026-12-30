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

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import org.jboss.weld.proxy.WeldClientProxy;
import org.junit.jupiter.api.Test;

import fr.paris.lutece.plugins.appointment.modules.management.business.search.MultiviewFilter;
import fr.paris.lutece.plugins.appointment.modules.management.service.IAppointmentSearchService;
import fr.paris.lutece.portal.business.user.AdminUser;
import fr.paris.lutece.portal.util.mvc.admin.MVCAdminJspBean;
import fr.paris.lutece.test.AdminUserUtils;
import fr.paris.lutece.test.LuteceTestCase;
import fr.paris.lutece.test.mocks.MockHttpServletRequest;
import fr.paris.lutece.test.mocks.MockHttpServletResponse;
import fr.paris.lutece.util.html.exception.LuteceFreemarkerException;
import jakarta.enterprise.inject.spi.CDI;

/**
 * Forms searched by the export of the multiview
 */
public class MultiviewAppointmentJspBeanExportTest extends LuteceTestCase
{
    private static final String RIGHT_MULTIVIEW = "MULTIVIEW_APPOINTMENT";

    /**
     * The export searches the forms of the user who exports, not the forms kept in the session by the last display
     */
    @Test
    public void testExportSearchesTheFormsOfTheUser( ) throws Exception
    {
        MultiviewAppointmentJspBean proxy = CDI.current( ).select( MultiviewAppointmentJspBean.class ).get( );
        MockHttpServletRequest request = new MockHttpServletRequest( );
        AdminUserUtils.registerAdminUserWithRight( request, new AdminUser( ), RIGHT_MULTIVIEW );
        proxy.init( request, RIGHT_MULTIVIEW );
        Object bean = ( proxy instanceof WeldClientProxy ) ? ( (WeldClientProxy) proxy ).getMetadata( ).getContextualInstance( ) : proxy;
        field( MVCAdminJspBean.class, "_response" ).set( bean, new MockHttpServletResponse( ) );

        MultiviewFilter filter = new MultiviewFilter( );
        filter.setIdFormList( List.of( -1, 4242 ) );
        List<List<Integer>> listSearchedForms = new ArrayList<>( );
        IAppointmentSearchService searchService = ( result, searchFilter, nStart, nSize, sort ) -> {
            listSearchedForms.add( searchFilter.getIdFormList( ) );
            return 0;
        };
        Field fieldService = field( MultiviewAppointmentJspBean.class, "_appointmentSearchService" );
        Object initialService = fieldService.get( bean );
        fieldService.set( bean, searchService );
        field( MultiviewAppointmentJspBean.class, "_filter" ).set( bean, filter );
        try
        {
            proxy.doExportAppointments( request );
        }
        catch( LuteceFreemarkerException e )
        {
            // The admin macros are not loaded by the tests
        }
        finally
        {
            fieldService.set( bean, initialService );
            field( MultiviewAppointmentJspBean.class, "_filter" ).set( bean, null );
        }

        // The user has the right on no form: only the empty item of the list remains
        assertEquals( List.of( -1 ), listSearchedForms.get( 0 ) );
    }

    private static Field field( Class<?> beanClass, String strName ) throws ReflectiveOperationException
    {
        Field field = beanClass.getDeclaredField( strName );
        field.setAccessible( true );
        return field;
    }
}
