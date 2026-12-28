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
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import jakarta.enterprise.context.ApplicationScoped;

import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.index.IndexWriterConfig.OpenMode;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

import fr.paris.lutece.portal.service.util.RepeatedErrorLog;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import fr.paris.lutece.portal.service.util.AppPathService;
import fr.paris.lutece.portal.service.util.AppPropertiesService;

@ApplicationScoped
public class LuceneAppointmentIndexFactory
{
    private static final Logger LOGGER = LogManager.getLogger( );
    private static final RepeatedErrorLog WRITER_ERRORS = new RepeatedErrorLog( LOGGER );
    private static final String KEY_WRITER = "writer";
    // Constants
    private static final String PATH_INDEX = "appointment-management.internalIndexer.lucene.indexPath";
    private static final String PATH_INDEX_IN_WEBAPP = "appointment-management.internalIndexer.lucene.indexInWebapp";
    private static final String SYSTEM_TMP_DIR = "java.io.tmpdir";

    private IndexWriter _indexWriter;

    /**
     * Create the IndexWriter with its configuration
     * 
     * @param bCreateIndex
     *            The boolean which tell if the index must be created
     * @return the created IndexWriter
     * @throws IOException
     *             - if there is a low level IO error
     */
    public IndexWriter getIndexWriter( Boolean bCreateIndex )
    {
        if ( _indexWriter == null || !_indexWriter.isOpen( ) )
        {
            try
            {
                Directory luceneDirectory = getDirectory( );

                if ( !DirectoryReader.indexExists( luceneDirectory ) )
                {
                    bCreateIndex = Boolean.TRUE;
                }

                IndexWriterConfig conf = new IndexWriterConfig( new StandardAnalyzer( ) );

                if ( Boolean.TRUE.equals( bCreateIndex ) )
                {
                    conf.setOpenMode( OpenMode.CREATE );
                }
                else
                {
                    conf.setOpenMode( OpenMode.APPEND );
                }
                _indexWriter = new IndexWriter( luceneDirectory, conf );
                long lFailures = WRITER_ERRORS.end( KEY_WRITER );
                if ( lFailures > 0 )
                {
                    LOGGER.info( "The appointment index is opened for writing again after {} failure(s) on this instance", lFailures );
                }
            }
            catch( IOException e )
            {
                WRITER_ERRORS.error( KEY_WRITER, "The appointment index cannot be opened for writing, the appointments are not indexed", e );
                return null;
            }
        }
        return _indexWriter;
    }

    /**
     * Return the Directory to use for the search, created when it does not exist yet: a fresh site has no index
     * directory, and the core no longer resolves a webapp path that does not exist.
     * 
     * @return the Directory to use for the search
     * @throws IOException
     *             - if the directory cannot be created or opened
     */
    public Directory getDirectory( ) throws IOException
    {
        Path path = getIndexPath( );
        Files.createDirectories( path );

        return FSDirectory.open( path );
    }

    /**
     * Resolve the configured index path: relative to the webapp when indexInWebapp is set, otherwise the configured path
     * itself, a leading java.io.tmpdir standing for the system temporary directory as for the core export path
     * 
     * @return the index path
     */
    private static Path getIndexPath( )
    {
        String strIndex = AppPropertiesService.getProperty( PATH_INDEX );
        if ( AppPropertiesService.getPropertyBoolean( PATH_INDEX_IN_WEBAPP, true ) )
        {
            return Paths.get( AppPathService.getWebAppPath( ), strIndex );
        }
        if ( strIndex.startsWith( SYSTEM_TMP_DIR ) )
        {
            return Paths.get( System.getProperty( SYSTEM_TMP_DIR ), strIndex.substring( SYSTEM_TMP_DIR.length( ) ) );
        }

        return Paths.get( strIndex );
    }
}
