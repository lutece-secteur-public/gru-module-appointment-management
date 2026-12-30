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
package fr.paris.lutece.plugins.appointment.modules.management.web;

import java.util.Map;
import fr.paris.lutece.portal.service.security.AccessLoggerConstants;
import java.sql.Date;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import jakarta.enterprise.context.SessionScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.servlet.http.HttpServletRequest;

import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;

import fr.paris.lutece.api.user.User;
import fr.paris.lutece.plugins.appointment.business.category.Category;
import fr.paris.lutece.plugins.appointment.business.category.CategoryHome;
import fr.paris.lutece.plugins.appointment.business.form.Form;
import fr.paris.lutece.plugins.appointment.business.form.FormHome;
import fr.paris.lutece.plugins.appointment.modules.management.business.search.AppointmentSearchItem;
import fr.paris.lutece.plugins.appointment.modules.management.business.search.MultiviewFilter;
import fr.paris.lutece.plugins.appointment.modules.management.service.IAppointmentSearchService;
import fr.paris.lutece.plugins.appointment.modules.management.service.search.AppointmentSearchEngine;
import fr.paris.lutece.plugins.appointment.modules.management.service.search.AppointmentSortConfig;
import fr.paris.lutece.plugins.appointment.service.AppointmentResourceIdService;
import fr.paris.lutece.plugins.appointment.service.AppointmentService;
import fr.paris.lutece.plugins.appointment.service.export.AppointmentExportService;
import fr.paris.lutece.plugins.appointment.service.export.ExcelAppointmentGenerator;
import fr.paris.lutece.plugins.appointment.web.dto.AppointmentDTO;
import fr.paris.lutece.plugins.filegenerator.service.TemporaryFileGeneratorService;
import fr.paris.lutece.portal.service.admin.AccessDeniedException;
import fr.paris.lutece.portal.service.security.SecurityTokenHandler;
import fr.paris.lutece.portal.service.security.SecurityTokenService;
import fr.paris.lutece.portal.service.i18n.I18nService;
import fr.paris.lutece.portal.service.rbac.RBACService;
import fr.paris.lutece.portal.service.util.AppPropertiesService;
import fr.paris.lutece.portal.service.workgroup.AdminWorkgroupService;
import fr.paris.lutece.portal.util.mvc.admin.MVCAdminJspBean;
import fr.paris.lutece.portal.util.mvc.admin.annotations.Controller;
import fr.paris.lutece.portal.util.mvc.commons.annotations.Action;
import fr.paris.lutece.portal.util.mvc.commons.annotations.View;
import fr.paris.lutece.portal.web.cdi.mvc.Models;
import fr.paris.lutece.portal.web.constants.Parameters;
import fr.paris.lutece.portal.web.util.LocalizedDelegatePaginator;
import fr.paris.lutece.util.ReferenceItem;
import fr.paris.lutece.util.ReferenceList;
import fr.paris.lutece.util.html.AbstractPaginator;

@Controller( controllerJsp = "MultiviewAppointment.jsp", controllerPath = "jsp/admin/plugins/appointment/modules/management/", right = "MULTIVIEW_APPOINTMENT", securityTokenEnabled = true )
@SessionScoped
@Named
public class MultiviewAppointmentJspBean extends MVCAdminJspBean
{
    private static final long serialVersionUID = 2621411978305115179L;

    private static final String PROPERTY_DEFAULT_LIST_ITEM_PER_PAGE = "appointment-management.itemsPerPage";
    private static final String JSP_MANAGE_APPOINTMENT = "jsp/admin/plugins/appointment/modules/management/MultiviewAppointment.jsp";

    // Parameters
    private static final String PARAMETER_PAGE_INDEX = "page_index";
    private static final String PARAMETER_SEARCH = "Search";
    private static final String PARAMETER_RESET = "reset";
    private static final String PARAMETER_SELECTED_DEFAULT_FIELD = "selectedDefaultFieldList";
    private static final String PARAMETER_STARTING_DATE = "startingDateOfSearch";
    private static final String PARAMETER_STARTING_TIME = "startingTimeOfSearch";
    private static final String PARAMETER_ENDING_DATE = "endingDateOfSearch";
    private static final String PARAMETER_ENDING_TIME = "endingTimeOfSearch";

    // Views
    private static final String MULTIVIEW_APPOINTMENTS = "multiview_appointments";

    // Actions
    private static final String ACTION_EXPORT_APPOINTMENTS = "doExportAppointments";

    // Templates
    private static final String TEMPLATE_MULTIVIEW_APPOINTMENT = "admin/plugins/appointment/modules/management/multiview_appointments.html";

    // Properties for page titles
    private static final String PROPERTY_PAGE_TITLE_MULTIVIEW_APPOINTMENTS = "module.appointment.management.multiview.appointment.pageTitle";
    private static final String UNRESERVED = "appointment.message.labelStatusUnreserved";
    private static final String RESERVED = "appointment.message.labelStatusReserved";

    // Messages
    private static final String MESSAGE_INVALID_STARTING_DATE = "module.appointment.management.multiview.errorInvalidStartingDate";
    private static final String MESSAGE_INVALID_STARTING_TIME = "module.appointment.management.multiview.errorInvalidStartingTime";
    private static final String MESSAGE_INVALID_ENDING_DATE = "module.appointment.management.multiview.errorInvalidEndingDate";
    private static final String MESSAGE_INVALID_ENDING_TIME = "module.appointment.management.multiview.errorInvalidEndingTime";

    // Marks
    private static final String MARK_APPOINTMENT_LIST = "appointment_list";
    private static final String MARK_PAGINATOR = "paginator";
    private static final String MARK_NB_ITEMS_PER_PAGE = "nb_items_per_page";
    private static final String MARK_LIST_STATUS = "listStatus";
    private static final String MARK_LIST_FORMS = "listForms";
    private static final String MARK_LIST_CATEGORIES = "listCategories";
    private static final String MARK_FILTER = "filter";
    private static final String MARK_LANGUAGE = "language";
    private static final String MARK_DEFAULT_FIELD_LIST = "defaultFieldList";

    private static final String START_DATE = "start_date";

    // Variables
    @Inject
    private IAppointmentSearchService _appointmentSearchService;
    @Inject
    private Models _models;
    @Inject
    private TemporaryFileGeneratorService _temporaryFileGeneratorService;
    @Inject
    private SecurityTokenService _securityTokenService;
    private String _strCurrentPageIndex;
    private int _nItemsPerPage;
    private AppointmentSortConfig _sortConfig;
    private MultiviewFilter _filter;

    /**
     * Return the view with the responses of all the appointments
     * 
     * @param request
     *            The request on which to retrieve informations
     * @return the view associated to the responses value of all forms
     */
    @View( value = MULTIVIEW_APPOINTMENTS, defaultView = true, securityTokenAction = ACTION_EXPORT_APPOINTMENTS )
    public String getMultiviewAppointments( HttpServletRequest request )
    {
        initiatePaginatorProperties( request );

        // If it is a new search
        if ( request.getParameter( PARAMETER_SEARCH ) != null )
        {
            // A search can be the first request of the session
            if ( _filter == null )
            {
                _filter = new MultiviewFilter( );
            }
            // Populate the filter, unless its period is invalid: an invalid filter is not kept in the session
            if ( isSearchPeriodValid( request ) )
            {
                populate( _filter, request );
                _strCurrentPageIndex = "1";
            }
        }
        else
            if ( request.getParameter( PARAMETER_RESET ) != null || _filter == null )
            {
                _filter = new MultiviewFilter( );
            }

        ReferenceList formList = getListForms( getUser( ) );
        _filter.setIdFormList( getListIdForms( formList ) );

        List<AppointmentSearchItem> appointmentList = new ArrayList<>( );
        int nbResults = _appointmentSearchService.search( appointmentList, _filter, getIndexStart( ), _nItemsPerPage, _sortConfig );
        LocalizedDelegatePaginator<AppointmentSearchItem> paginator = new LocalizedDelegatePaginator<>( appointmentList, _nItemsPerPage, JSP_MANAGE_APPOINTMENT,
                PARAMETER_PAGE_INDEX, _strCurrentPageIndex, nbResults, getLocale( ) );

        _models.put( MARK_NB_ITEMS_PER_PAGE, String.valueOf( _nItemsPerPage ) );
        _models.put( MARK_PAGINATOR, paginator );
        _models.put( MARK_APPOINTMENT_LIST, paginator.getPageItems( ) );
        _models.put( MARK_LIST_STATUS, getListStatus( ) );
        _models.put( MARK_FILTER, _filter );
        _models.put( MARK_LANGUAGE, getLocale( ) );
        _models.put( MARK_LIST_FORMS, formList );
        _models.put( MARK_LIST_CATEGORIES, getListCategories( ) );
        _models.put( MARK_DEFAULT_FIELD_LIST, AppointmentExportService.getDefaultColumnList( getLocale( ) ) );
        _models.put( SecurityTokenHandler.MARK_CSRF_TOKEN, _securityTokenService.getToken( request, ACTION_EXPORT_APPOINTMENTS ) );

        return getPage( PROPERTY_PAGE_TITLE_MULTIVIEW_APPOINTMENTS, TEMPLATE_MULTIVIEW_APPOINTMENT, _models );
    }

    /**
     * Do download a file from an appointment response
     * 
     * @param request
     *            The request
     * @param response
     *            The response
     * @return nothing.
     * @throws AccessDeniedException
     *             If the user is not authorized to access this feature
     */
    @Action( ACTION_EXPORT_APPOINTMENTS )
    public String doExportAppointments( HttpServletRequest request ) throws AccessDeniedException
    {
        Locale locale = getLocale( );
        List<AppointmentDTO> listAppointmentsDTO = new ArrayList<>( );
        if ( _filter != null )
        {
            // The filter of the session keeps the forms of the last display: they are read again for the user who exports
            _filter.setIdFormList( getListIdForms( getListForms( getUser( ) ) ) );
            List<AppointmentSearchItem> appointmentList = new ArrayList<>( );
            _appointmentSearchService.search( appointmentList, _filter, 0, 0, _sortConfig );

            for ( AppointmentSearchItem item : appointmentList )
            {
                listAppointmentsDTO.add( AppointmentService.buildAppointmentDTOFromIdAppointment( item.getIdAppointment( ) ) );
            }
        }

        List<String> defaultColumnList = new ArrayList<>( );
        if ( ArrayUtils.isNotEmpty( request.getParameterValues( PARAMETER_SELECTED_DEFAULT_FIELD ) ) )
        {
            defaultColumnList = Arrays.asList( request.getParameterValues( PARAMETER_SELECTED_DEFAULT_FIELD ) );
        }

        ExcelAppointmentGenerator generator = new ExcelAppointmentGenerator( defaultColumnList, locale, listAppointmentsDTO, new ArrayList<>( ) );

        _temporaryFileGeneratorService.generateFile( generator, getUser( ) );
        logAdminAction( AccessLoggerConstants.EVENT_TYPE_READ, "appointment.exportMultiviewAppointments", Map.of( "appointments", listAppointmentsDTO.size( ) ) );
        addInfo( "appointment.export.async.message", locale );

        return getMultiviewAppointments( request );
    }

    /**
     * Check the dates and the hours of the period of a new search. An invalid value is reported by an error message.
     * 
     * @param request
     *            The request of the search
     * @return true if the dates and the hours of the request are empty or valid
     */
    private boolean isSearchPeriodValid( HttpServletRequest request )
    {
        // The dates are converted as the filter will be: a date that the conversion cannot read becomes null
        MultiviewFilter filter = new MultiviewFilter( );
        populate( filter, request );

        boolean bValid = isDateValid( request.getParameter( PARAMETER_STARTING_DATE ), filter.getStartingDateOfSearch( ), MESSAGE_INVALID_STARTING_DATE );
        bValid &= isTimeValid( request.getParameter( PARAMETER_STARTING_TIME ), MESSAGE_INVALID_STARTING_TIME );
        bValid &= isDateValid( request.getParameter( PARAMETER_ENDING_DATE ), filter.getEndingDateOfSearch( ), MESSAGE_INVALID_ENDING_DATE );
        bValid &= isTimeValid( request.getParameter( PARAMETER_ENDING_TIME ), MESSAGE_INVALID_ENDING_TIME );

        return bValid;
    }

    private boolean isDateValid( String strDate, Date date, String strErrorKey )
    {
        if ( StringUtils.isNotBlank( strDate ) && date == null )
        {
            addError( strErrorKey, getLocale( ) );
            return false;
        }
        return true;
    }

    private boolean isTimeValid( String strTime, String strErrorKey )
    {
        if ( StringUtils.isNotBlank( strTime ) && AppointmentSearchEngine.parseTime( strTime ) == null )
        {
            addError( strErrorKey, getLocale( ) );
            return false;
        }
        return true;
    }

    private void initiatePaginatorProperties( HttpServletRequest request )
    {
        _strCurrentPageIndex = AbstractPaginator.getPageIndex( request, AbstractPaginator.PARAMETER_PAGE_INDEX, _strCurrentPageIndex );
        int nDefaultItemsPerPage = AppPropertiesService.getPropertyInt( PROPERTY_DEFAULT_LIST_ITEM_PER_PAGE, 50 );
        _nItemsPerPage = AbstractPaginator.getItemsPerPage( request, AbstractPaginator.PARAMETER_ITEMS_PER_PAGE, _nItemsPerPage, nDefaultItemsPerPage );


        String sortName = request.getParameter( Parameters.SORTED_ATTRIBUTE_NAME );
        String sortOrderAsc = request.getParameter( Parameters.SORTED_ASC );

        // The links of the paginator carry no sort: keep the sort of the session, unless the search is reset
        if ( StringUtils.isEmpty( sortName ) && _sortConfig != null && request.getParameter( PARAMETER_RESET ) == null )
        {
            return;
        }
        if ( StringUtils.isEmpty( sortName ) )
        {
            sortName = START_DATE;
        }

        boolean bDesc = Boolean.TRUE; //DEFAULT DESC ORDER
        if ( StringUtils.isNotEmpty( sortOrderAsc ) )
        {
            bDesc = !Boolean.parseBoolean( sortOrderAsc );
        }

        _sortConfig = new AppointmentSortConfig( sortName, bDesc );

    }

    /**
     * Return the current page index as int
     * 
     * @return the current page index
     */
    private int getCurrentPageIndex( )
    {
        if ( _strCurrentPageIndex != null )
        {
            return Integer.parseInt( _strCurrentPageIndex );
        }
        return 1;
    }

    /**
     * Get the index start
     * 
     * @return the started index
     */
    private int getIndexStart( )
    {
        return ( getCurrentPageIndex( ) - 1 ) * _nItemsPerPage;
    }

    private List<Integer> getListIdForms( ReferenceList formList )
    {
        return formList.stream( ).map( ReferenceItem::getCode ).map( Integer::parseInt ).collect( Collectors.toList( ) );
    }

    /**
     * Get the forms whose appointments the user may view, with the same permission as the page and the export of the appointments of a form
     * 
     * @param user
     *            The user
     * @return the forms, after an empty item
     */
    private ReferenceList getListForms( User user )
    {
        ReferenceList refListForms = new ReferenceList( );
        refListForms.addItem( -1, StringUtils.EMPTY );

        List<Form> formList = FormHome.findAllForms( );
        formList = (List<Form>) AdminWorkgroupService.getAuthorizedCollection( formList, user );
        formList = (List<Form>) RBACService.getAuthorizedCollection( formList, AppointmentResourceIdService.PERMISSION_VIEW_APPOINTMENT, user );

        for ( Form form : formList )
        {
            refListForms.addItem( form.getIdForm( ), form.getTitle( ) );
        }
        return refListForms;
    }

    private ReferenceList getListCategories( )
    {
        ReferenceList refListForms = new ReferenceList( );
        refListForms.addItem( -1, StringUtils.EMPTY );

        List<Category> categoryList = CategoryHome.findAllCategories( );
        for ( Category category : categoryList )
        {
            refListForms.addItem( category.getIdCategory( ), category.getLabel( ) );
        }
        return refListForms;
    }

    /**
     * List of all the available status of an appointment
     * 
     * @return the list of the status
     */
    private ReferenceList getListStatus( )
    {
        ReferenceList refListStatus = new ReferenceList( );
        refListStatus.addItem( -1, StringUtils.EMPTY );
        refListStatus.addItem( 0, I18nService.getLocalizedString( RESERVED, getLocale( ) ) );
        refListStatus.addItem( 1, I18nService.getLocalizedString( UNRESERVED, getLocale( ) ) );
        return refListStatus;
    }
}
