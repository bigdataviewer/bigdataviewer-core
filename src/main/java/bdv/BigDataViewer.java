/*
 * #%L
 * BigDataViewer core classes with minimal dependencies.
 * %%
 * Copyright (C) 2012 - 2026 BigDataViewer developers.
 * %%
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 * 
 * 1. Redistributions of source code must retain the above copyright notice,
 *    this list of conditions and the following disclaimer.
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 *    this list of conditions and the following disclaimer in the documentation
 *    and/or other materials provided with the distribution.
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
 * #L%
 */
package bdv;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import javax.swing.ActionMap;
import javax.swing.JFileChooser;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileFilter;

import org.jdom2.Document;
import org.jdom2.Element;
import org.jdom2.JDOMException;
import org.jdom2.input.SAXBuilder;
import org.jdom2.output.Format;
import org.jdom2.output.XMLOutputter;
import org.scijava.ui.behaviour.io.InputTriggerConfig;
import org.scijava.ui.behaviour.io.yaml.YamlConfigIO;
import org.scijava.ui.behaviour.util.Actions;

import bdv.cache.CacheControl;
import bdv.cache.CacheControl.CacheControls;
import bdv.export.ProgressWriter;
import bdv.export.ProgressWriterConsole;
import bdv.spimdata.SpimDataMinimal;
import bdv.spimdata.WrapBasicImgLoader;
import bdv.spimdata.XmlIoSpimDataMinimal;
import bdv.tools.HelpDialog;
import bdv.tools.InitializeViewerState;
import bdv.tools.PreferencesDialog;
import bdv.tools.RecordMaxProjectionDialog;
import bdv.tools.RecordMovieDialog;
import bdv.tools.VisibilityAndGroupingDialog;
import bdv.tools.bookmarks.Bookmarks;
import bdv.tools.bookmarks.BookmarksEditor;
import bdv.tools.brightness.BrightnessDialog;
import bdv.tools.brightness.ConverterSetup;
import bdv.tools.brightness.MinMaxGroup;
import bdv.tools.brightness.RealARGBColorConverterSetup;
import bdv.tools.brightness.SetupAssignments;
import bdv.tools.crop.CropDialog;
import bdv.tools.links.LinkActions;
import bdv.tools.links.PasteSettings;
import bdv.tools.links.ResourceManager;
import bdv.tools.links.resource.SpimDataMinimalFileResource;
import bdv.tools.links.resource.SpimDataSetupSourceResource;
import bdv.tools.links.resource.TransformedSourceResource;
import bdv.tools.transformation.ManualTransformation;
import bdv.tools.transformation.ManualTransformationEditor;
import bdv.tools.transformation.TransformedSource;
import bdv.ui.UIUtils;
import bdv.ui.appearance.AppearanceManager;
import bdv.ui.appearance.AppearanceSettingsPage;
import bdv.ui.keymap.Keymap;
import bdv.ui.keymap.KeymapManager;
import bdv.ui.keymap.KeymapSettingsPage;
import bdv.ui.links.LinkCard;
import bdv.ui.links.LinkSettingsManager;
import bdv.ui.links.LinkSettingsPage;
import bdv.viewer.ConverterSetups;
import bdv.viewer.NavigationActions;
import bdv.viewer.SourceAndConverter;
import bdv.viewer.ViewerFrame;
import bdv.viewer.ViewerOptions;
import bdv.viewer.ViewerPanel;
import bdv.viewer.ViewerState;
import dev.dirs.ProjectDirectories;
import mpicbg.spim.data.SpimDataException;
import mpicbg.spim.data.generic.AbstractSpimData;
import mpicbg.spim.data.generic.sequence.AbstractSequenceDescription;
import mpicbg.spim.data.generic.sequence.BasicViewSetup;
import mpicbg.spim.data.sequence.Angle;
import mpicbg.spim.data.sequence.Channel;
import net.imglib2.Volatile;
import net.imglib2.converter.Converter;
import net.imglib2.display.ColorConverter;
import net.imglib2.display.RealARGBColorConverter;
import net.imglib2.display.ScaledARGBConverter;
import net.imglib2.type.numeric.ARGBType;
import net.imglib2.type.numeric.NumericType;
import net.imglib2.type.numeric.RealType;
import net.imglib2.type.volatiles.VolatileARGBType;

public class BigDataViewer
{
	public static String configDir = ProjectDirectories.from( "sc", "fiji", "bigdataviewer" ).configDir;

	private final ViewerOptions.Values optionValues;

	private final CacheControls cacheControls;

	protected final ViewerFrame viewerFrame;

	protected final ViewerPanel viewer;

	protected final SetupAssignments setupAssignments;

	protected final ManualTransformation manualTransformation;

	protected final Bookmarks bookmarks;

	protected final BrightnessDialog brightnessDialog;

	protected final CropDialog cropDialog;

	protected final RecordMovieDialog movieDialog;

	protected final RecordMaxProjectionDialog movieMaxProjectDialog;

	protected final VisibilityAndGroupingDialog activeSourcesDialog;

	protected final HelpDialog helpDialog;

	private final KeymapManager keymapManager;

	private final AppearanceManager appearanceManager;

	private final LinkSettingsManager linkSettingsManager;

	private final ResourceManager resourceManager;

	protected final PreferencesDialog preferencesDialog;

	protected final ManualTransformationEditor manualTransformationEditor;

	protected final BookmarksEditor bookmarkEditor;

	protected final JFileChooser fileChooser;

	protected File proposedSettingsFile;

	public void toggleManualTransformation()
	{
		manualTransformationEditor.toggle();
	}

	public void initSetBookmark()
	{
		bookmarkEditor.initSetBookmark();
	}

	public void initGoToBookmark()
	{
		bookmarkEditor.initGoToBookmark();
	}

	public void initGoToBookmarkRotation()
	{
		bookmarkEditor.initGoToBookmarkRotation();
	}

	private static String createSetupName( final BasicViewSetup setup )
	{
		if ( setup.hasName() )
			return setup.getName();

		String name = "";

		final Angle angle = setup.getAttribute( Angle.class );
		if ( angle != null )
			name += ( name.isEmpty() ? "" : " " ) + "a " + angle.getName();

		final Channel channel = setup.getAttribute( Channel.class );
		if ( channel != null )
			name += ( name.isEmpty() ? "" : " " ) + "c " + channel.getName();

		return name;
	}

	/**
	 * Create standard converter from the given {@code type} to ARGB:
	 * <ul>
	 * <li>For {@code RealType}s a {@link RealARGBColorConverter} is
	 * returned.</li>
	 * <li>For {@code ARGBType}s a {@link ScaledARGBConverter.ARGB} is
	 * returned.</li>
	 * <li>For {@code VolatileARGBType}s a
	 * {@link ScaledARGBConverter.VolatileARGB} is returned.</li>
	 * </ul>
	 */
	@SuppressWarnings( "unchecked" )
	public static < T extends NumericType< T > > Converter< T, ARGBType > createConverterToARGB( final T type )
	{
		if ( type instanceof RealType )
		{
			final RealType< ? > t = ( RealType< ? > ) type;
			final double typeMin = Math.max( 0, Math.min( t.getMinValue(), 65535 ) );
			final double typeMax = Math.max( 0, Math.min( t.getMaxValue(), 65535 ) );
			return ( Converter< T, ARGBType > ) RealARGBColorConverter.create( t, typeMin, typeMax );
		}
		else if ( type instanceof ARGBType )
			return ( Converter< T, ARGBType > ) new ScaledARGBConverter.ARGB( 0, 255 );
		else if ( type instanceof VolatileARGBType )
			return ( Converter< T, ARGBType > ) new ScaledARGBConverter.VolatileARGB( 0, 255 );
		else
			throw new IllegalArgumentException( "ImgLoader of type " + type.getClass() + " not supported." );
	}

	/**
	 * Create a {@code ConverterSetup} for the given {@code SourceAndConverter}.
	 * {@link SourceAndConverter#asVolatile() Nested volatile}
	 * {@code SourceAndConverter} are added to the {@code ConverterSetup} if
	 * present. If {@code SourceAndConverter} does not comprise a
	 * {@code ColorConverter}, returns {@code null}.
	 *
	 * @param soc
	 *            {@code SourceAndConverter} for which to create a
	 *            {@code ConverterSetup}
	 * @param setupId
	 *            setupId of the created {@code ConverterSetup}
	 * @return a new {@code ConverterSetup} or {@code null}
	 */
	public static ConverterSetup createConverterSetup( final SourceAndConverter< ? > soc, final int setupId )
	{
		final List< ColorConverter > converters = new ArrayList<>();

		final Converter< ?, ARGBType > c = soc.getConverter();
		if ( c instanceof ColorConverter )
			converters.add( ( ColorConverter ) c );

		final SourceAndConverter< ? extends Volatile< ? > > vsoc = soc.asVolatile();
		if ( vsoc != null )
		{
			final Converter< ?, ARGBType > vc = vsoc.getConverter();
			if ( vc instanceof ColorConverter )
				converters.add( ( ColorConverter ) vc );
		}

		if ( converters.isEmpty() )
			return null;
		else
			return new RealARGBColorConverterSetup( setupId, converters );
	}

	/**
	 * Decorate source with an extra transformation, that can be edited manually
	 * in this viewer. {@link SourceAndConverter#asVolatile() Nested volatile}
	 * {@code SourceAndConverter} are wrapped as well, if present.
	 */
	public static < T, V extends Volatile< T > > SourceAndConverter< T > wrapWithTransformedSource( final SourceAndConverter< T > soc )
	{
		return wrapWithTransformedSource( soc, null );
	}

	/**
	 * Decorate source with an extra transformation, that can be edited manually
	 * in this viewer. {@link SourceAndConverter#asVolatile() Nested volatile}
	 * {@code SourceAndConverter} are wrapped as well, if present.
	 *
	 * @param soc
	 * 		source to decorate
	 * @param resources
	 * 		if non-null, a {@code ResourceSpec} for the created {@code TransformedSource} wrapper.
	 *
	 * @return {@code TransformedSource} wrapper around {@code soc}
	 */
	public static < T, V extends Volatile< T > > SourceAndConverter< T > wrapWithTransformedSource( final SourceAndConverter< T > soc, final ResourceManager resources )
	{
		final TransformedSource< T > ts = new TransformedSource<>( soc.getSpimSource() );

		final SourceAndConverter< V > vtsoc;
		if ( soc.asVolatile() == null )
		{
			vtsoc = null;
		}
		else
		{
			@SuppressWarnings( "unchecked" )
			final SourceAndConverter< V > vsoc = ( SourceAndConverter< V > ) soc.asVolatile();
			final TransformedSource< V > vts = new TransformedSource<>( vsoc.getSpimSource(), ts );
			vtsoc = new SourceAndConverter<>( vts, vsoc.getConverter() );
		}

		final SourceAndConverter< T > tsoc = new SourceAndConverter<>( ts, soc.getConverter(), vtsoc );
		if (resources != null)
		{
			final TransformedSourceResource.Spec spec = new TransformedSourceResource.Spec(
					resources.getResourceSpec( soc ) );
			resources.put( tsoc, spec );
			resources.keepAlive( tsoc, soc );
		}
		return tsoc;
	}

	private static < T extends NumericType< T >, V extends Volatile< T > & NumericType< V > > void initSetupNumericType(
			final AbstractSpimData< ? > spimData,
			final BasicViewSetup setup,
			final List< ConverterSetup > converterSetups,
			final List< SourceAndConverter< ? > > sources,
			final ResourceManager resources )
	{
		final int setupId = setup.getId();
		final String setupName = createSetupName( setup );
		final SourceAndConverter< T > soc = createSetupSourceNumericType( spimData, setupId, setupName, resources );
		final SourceAndConverter< T > tsoc = wrapWithTransformedSource( soc, resources );
		sources.add( tsoc );

		final ConverterSetup converterSetup = createConverterSetup( tsoc, setupId );
		if ( converterSetup != null )
			converterSetups.add( converterSetup );
	}

	public static < T extends NumericType< T >, V extends Volatile< T > & NumericType< V > > SourceAndConverter< T > createSetupSourceNumericType(
			final AbstractSpimData< ? > spimData,
			final int setupId,
			final String name,
			final ResourceManager resources )
	{
		final ViewerImgLoader imgLoader = ( ViewerImgLoader ) spimData.getSequenceDescription().getImgLoader();
		@SuppressWarnings( "unchecked" )
		final ViewerSetupImgLoader< T, V > setupImgLoader = ( ViewerSetupImgLoader< T, V > ) imgLoader.getSetupImgLoader( setupId );
		if ( setupImgLoader == null )
			throw new IllegalArgumentException( "No SetupImgLoader for setup ID " + setupId + " found." );

		final T type = setupImgLoader.getImageType();
		final V volatileType = setupImgLoader.getVolatileImageType();

		if ( ! ( type instanceof NumericType ) )
			throw new IllegalArgumentException( "ImgLoader of type " + type.getClass() + " not supported." );

		SourceAndConverter< V > vsoc = null;
		if ( volatileType != null )
		{
			final VolatileSpimSource< V > vs = new VolatileSpimSource<>( spimData, setupId, name );
			vsoc = new SourceAndConverter<>( vs, createConverterToARGB( volatileType ) );
		}

		final SpimSource< T > s = new SpimSource<>( spimData, setupId, name );
		final SourceAndConverter< T > soc = new SourceAndConverter<>( s, createConverterToARGB( type ), vsoc );
		if (resources != null)
		{
			final SpimDataSetupSourceResource.Spec spec = new SpimDataSetupSourceResource.Spec(
					resources.getResourceSpec( spimData ),
					setupId, name );
			resources.put( soc, spec );
			resources.keepAlive( soc, spimData );
		}
		return soc;
	}

	public static void initSetups(
			final AbstractSpimData< ? > spimData,
			final List< ConverterSetup > converterSetups,
			final List< SourceAndConverter< ? > > sources )
	{
		for ( final BasicViewSetup setup : spimData.getSequenceDescription().getViewSetupsOrdered() )
			initSetupNumericType( spimData, setup, converterSetups, sources, null );
	}

	public static void initSetups(
			final AbstractSpimData< ? > spimData,
			final List< ConverterSetup > converterSetups,
			final List< SourceAndConverter< ? > > sources,
			final ResourceManager resources )
	{
		for ( final BasicViewSetup setup : spimData.getSequenceDescription().getViewSetupsOrdered() )
			initSetupNumericType( spimData, setup, converterSetups, sources, resources );
	}

	@Deprecated
	public BigDataViewer( final ArrayList< ConverterSetup > converterSetups, final ArrayList< SourceAndConverter< ? > > sources, final AbstractSpimData< ? > spimData, final int numTimepoints, final CacheControl cache, final String windowTitle, final ProgressWriter progressWriter, final ViewerOptions options )
	{
		this( ( List< ConverterSetup > ) converterSetups, sources, spimData, numTimepoints, cache, windowTitle, progressWriter, options );
	}

	/**
	 *
	 * @param converterSetups
	 *            list of {@link ConverterSetup} that control min/max and color
	 *            of sources.
	 * @param sources
	 *            list of pairs of source of some type and converter from that
	 *            type to ARGB.
	 * @param spimData
	 *            may be null. The {@link AbstractSpimData} of the dataset (if
	 *            there is one). If it exists, it is used to set up a "Crop"
	 *            dialog.
	 * @param numTimepoints
	 *            the number of timepoints in the dataset.
	 * @param cache
	 *            handle to cache. This is used to control io timing.
	 * @param windowTitle
	 *            title of the viewer window.
	 * @param progressWriter
	 *            a {@link ProgressWriter} to which BDV may report progress
	 *            (currently only used in the "Record Movie" dialog).
	 * @param options
	 *            optional parameters.
	 */
	public BigDataViewer(
			final List< ConverterSetup > converterSetups,
			final List< SourceAndConverter< ? > > sources,
			final AbstractSpimData< ? > spimData,
			final int numTimepoints,
			final CacheControl cache,
			final String windowTitle,
			final ProgressWriter progressWriter,
			final ViewerOptions options )
	{
		optionValues = options.values;
		final KeymapManager optionsKeymapManager = optionValues.getKeymapManager();
		final AppearanceManager optionsAppearanceManager = optionValues.getAppearanceManager();
		final LinkSettingsManager optionsLinkSettingsManager = optionValues.getLinkSettingsManager();
		keymapManager = optionsKeymapManager != null ? optionsKeymapManager : new KeymapManager( configDir );
		appearanceManager = optionsAppearanceManager != null ? optionsAppearanceManager : new AppearanceManager( configDir );
		linkSettingsManager = optionsLinkSettingsManager != null ? optionsLinkSettingsManager : new LinkSettingsManager( configDir );
		resourceManager = optionValues.getResourceManager();

		InputTriggerConfig inputTriggerConfig = optionValues.getInputTriggerConfig();
		final Keymap keymap = this.keymapManager.getForwardSelectedKeymap();
		if ( inputTriggerConfig == null )
			inputTriggerConfig = keymap.getConfig();

		if ( cache instanceof CacheControls )
			cacheControls = ( ( CacheControls ) cache );
		else
		{
			cacheControls = new CacheControls();
			cacheControls.addCacheControl( cache );
		}

		viewerFrame = new ViewerFrame( sources, numTimepoints, cacheControls, keymapManager, appearanceManager, options.inputTriggerConfig( inputTriggerConfig ) );
		if ( windowTitle != null )
			viewerFrame.setTitle( windowTitle );
		viewer = viewerFrame.getViewerPanel();

		manualTransformation = new ManualTransformation( viewer );
		manualTransformationEditor = new ManualTransformationEditor( viewer, viewerFrame.getKeybindings() );

		bookmarks = new Bookmarks();
		bookmarkEditor = new BookmarksEditor( viewer, viewerFrame.getKeybindings(), bookmarks );

		final ConverterSetups setups = viewerFrame.getConverterSetups();
		if ( converterSetups.size() != sources.size() )
			System.err.println( "WARNING! Constructing BigDataViewer, with converterSetups.size() that is not the same as sources.size()." );
		final int numSetups = Math.min( converterSetups.size(), sources.size() );
		for ( int i = 0; i < numSetups; ++i )
		{
			final SourceAndConverter< ? > source = sources.get( i );
			final ConverterSetup setup = converterSetups.get( i );
			if ( setup != null )
				setups.put( source, setup );
		}

		setupAssignments = new SetupAssignments( converterSetups, 0, 65535 );
		if ( setupAssignments.getMinMaxGroups().size() > 0 )
		{
			final MinMaxGroup group = setupAssignments.getMinMaxGroups().get( 0 );
			for ( final ConverterSetup setup : setupAssignments.getConverterSetups() )
				setupAssignments.moveSetupToGroup( setup, group );
		}

		brightnessDialog = new BrightnessDialog( viewerFrame, setupAssignments );

		if (spimData != null )
			viewer.getSourceInfoOverlayRenderer().setTimePointsOrdered( spimData.getSequenceDescription().getTimePoints().getTimePointsOrdered() );

		cropDialog = ( spimData == null ) ? null : new CropDialog( viewerFrame, viewer, spimData.getSequenceDescription() );

		movieDialog = new RecordMovieDialog( viewerFrame, viewer, progressWriter );
		// this is just to get updates of window size:
		viewer.getDisplay().overlays().add( movieDialog );

		movieMaxProjectDialog = new RecordMaxProjectionDialog( viewerFrame, viewer, progressWriter );
		// this is just to get updates of window size:
		viewer.getDisplay().overlays().add( movieMaxProjectDialog );

		activeSourcesDialog = new VisibilityAndGroupingDialog( viewerFrame, viewer.state() );

		helpDialog = new HelpDialog( viewerFrame );

		fileChooser = new JFileChooser();
		fileChooser.setFileFilter( new FileFilter()
		{
			@Override
			public String getDescription()
			{
				return "xml files";
			}

			@Override
			public boolean accept( final File f )
			{
				if ( f.isDirectory() )
					return true;
				if ( f.isFile() )
				{
					final String s = f.getName();
					final int i = s.lastIndexOf( '.' );
					if ( i > 0 && i < s.length() - 1 )
					{
						final String ext = s.substring( i + 1 ).toLowerCase();
						return ext.equals( "xml" );
					}
				}
				return false;
			}
		} );

		preferencesDialog = new PreferencesDialog( viewerFrame, keymap, new String[] { KeyConfigContexts.BIGDATAVIEWER } );
		preferencesDialog.addPage( new AppearanceSettingsPage( "Appearance", appearanceManager ) );
		preferencesDialog.addPage( new KeymapSettingsPage( "Keymap", this.keymapManager, this.keymapManager.getCommandDescriptions() ) );
		preferencesDialog.addPage( new LinkSettingsPage( "Links", linkSettingsManager ) );
		appearanceManager.appearance().updateListeners().add( viewerFrame::repaint );
		appearanceManager.addLafComponent( fileChooser );
		SwingUtilities.invokeLater(() -> appearanceManager.updateLookAndFeel());

		final Actions navigationActions = new Actions( inputTriggerConfig, "bdv", "navigation" );
		navigationActions.install( viewerFrame.getKeybindings(), "navigation" );
		NavigationActions.install( navigationActions, viewer, optionValues.is2D() );

		final Actions bdvActions = new Actions( inputTriggerConfig, "bdv" );
		bdvActions.install( viewerFrame.getKeybindings(), "bdv" );
		BigDataViewerActions.install( bdvActions, this );

		final Actions linkActions = new Actions( inputTriggerConfig, "bdv" );
		linkActions.install( viewerFrame.getKeybindings(), "links" );
		final PasteSettings pasteSettings = linkSettingsManager.linkSettings().pasteSettings();
		LinkActions.install( linkActions, viewerFrame.getViewerPanel(), pasteSettings, resourceManager );

		LinkCard.install( linkSettingsManager.linkSettings(), viewerFrame.getCardPanel() );

		keymap.updateListeners().add( () -> {
			navigationActions.updateKeyConfig( keymap.getConfig() );
			bdvActions.updateKeyConfig( keymap.getConfig() );
			linkActions.updateKeyConfig( keymap.getConfig() );
			viewerFrame.getTransformBehaviours().updateKeyConfig( keymap.getConfig() );
		} );

		final JMenuBar menubar = new JMenuBar();
		JMenu menu = new JMenu( "File" );
		menubar.add( menu );

		final ActionMap actionMap = viewerFrame.getKeybindings().getConcatenatedActionMap();
		final JMenuItem miLoadSettings = new JMenuItem( actionMap.get( BigDataViewerActions.LOAD_SETTINGS ) );
		miLoadSettings.setText( "Load settings" );
		menu.add( miLoadSettings );

		final JMenuItem miSaveSettings = new JMenuItem( actionMap.get( BigDataViewerActions.SAVE_SETTINGS ) );
		miSaveSettings.setText( "Save settings" );
		menu.add( miSaveSettings );

		menu.addSeparator();

		final JMenuItem miPreferences = new JMenuItem( actionMap.get( BigDataViewerActions.PREFERENCES_DIALOG ) );
		miPreferences.setText( "Preferences..." );
		menu.add( miPreferences );

		menu = new JMenu( "Settings" );
		menubar.add( menu );

		final JMenuItem miBrightness = new JMenuItem( actionMap.get( BigDataViewerActions.BRIGHTNESS_SETTINGS ) );
		miBrightness.setText( "Brightness & Color" );
		menu.add( miBrightness );

		final JMenuItem miVisibility = new JMenuItem( actionMap.get( BigDataViewerActions.VISIBILITY_AND_GROUPING ) );
		miVisibility.setText( "Visibility & Grouping" );
		menu.add( miVisibility );

		menu = new JMenu( "Tools" );
		menubar.add( menu );

		if ( cropDialog != null )
		{
			final JMenuItem miCrop = new JMenuItem( actionMap.get( BigDataViewerActions.CROP ) );
			miCrop.setText( "Crop" );
			menu.add( miCrop );
		}

		final JMenuItem miMovie = new JMenuItem( actionMap.get( BigDataViewerActions.RECORD_MOVIE ) );
		miMovie.setText( "Record Movie" );
		menu.add( miMovie );

		final JMenuItem miMaxProjectMovie = new JMenuItem( actionMap.get( BigDataViewerActions.RECORD_MAX_PROJECTION_MOVIE ) );
		miMaxProjectMovie.setText( "Record Max-Projection Movie" );
		menu.add( miMaxProjectMovie );

		final JMenuItem miManualTransform = new JMenuItem( actionMap.get( BigDataViewerActions.MANUAL_TRANSFORM ) );
		miManualTransform.setText( "Manual Transform" );
		menu.add( miManualTransform );

		menu = new JMenu( "Help" );
		menubar.add( menu );

		final JMenuItem miHelp = new JMenuItem( actionMap.get( BigDataViewerActions.SHOW_HELP ) );
		miHelp.setText( "Show Help" );
		menu.add( miHelp );

		viewerFrame.setJMenuBar( menubar );
	}

	public static BigDataViewer open( final AbstractSpimData< ? > spimData, final String windowTitle, final ProgressWriter progressWriter, final ViewerOptions options )
	{
		if ( WrapBasicImgLoader.wrapImgLoaderIfNecessary( spimData ) )
		{
			System.err.println( "WARNING:\nOpening <SpimData> dataset that is not suited for interactive browsing.\nConsider resaving as HDF5 for better performance." );
		}

		final ArrayList< ConverterSetup > converterSetups = new ArrayList<>();
		final ArrayList< SourceAndConverter< ? > > sources = new ArrayList<>();
		final ResourceManager resources = options.values.getResourceManager();
		initSetups( spimData, converterSetups, sources, resources );

		final AbstractSequenceDescription< ?, ?, ? > seq = spimData.getSequenceDescription();
		final int numTimepoints = seq.getTimePoints().size();
		final CacheControl cache = ( ( ViewerImgLoader ) seq.getImgLoader() ).getCacheControl();

		final BigDataViewer bdv = new BigDataViewer( converterSetups, sources, spimData, numTimepoints, cache, windowTitle, progressWriter, options );

		WrapBasicImgLoader.removeWrapperIfPresent( spimData );

		bdv.viewerFrame.setVisible( true );
		InitializeViewerState.initTransform( bdv.viewer );
		return bdv;
	}

	public static BigDataViewer open( final String xmlFilename, final String windowTitle, final ProgressWriter progressWriter, final ViewerOptions options ) throws SpimDataException
	{
		final SpimDataMinimal spimData = new XmlIoSpimDataMinimal().load( xmlFilename );
		final ResourceManager resources = options.values.getResourceManager();
		resources.put( spimData, new SpimDataMinimalFileResource.Spec( xmlFilename ) );
		final BigDataViewer bdv = open( spimData, windowTitle, progressWriter, options );
		if ( !bdv.tryLoadSettings( xmlFilename ) )
			InitializeViewerState.initBrightness( 0.001, 0.999, bdv.viewerFrame );
		return bdv;
	}

	public static BigDataViewer open(
			final ArrayList< ConverterSetup > converterSetups,
			final ArrayList< SourceAndConverter< ? > > sources,
			final int numTimepoints,
			final CacheControl cache,
			final String windowTitle,
			final ProgressWriter progressWriter,
			final ViewerOptions options )
	{
		final BigDataViewer bdv = new BigDataViewer( converterSetups, sources, null, numTimepoints, cache, windowTitle, progressWriter, options );
		bdv.viewerFrame.setVisible( true );
		InitializeViewerState.initTransform( bdv.viewer );
		return bdv;
	}

	public ViewerPanel getViewer()
	{
		return viewer;
	}

	public ViewerFrame getViewerFrame()
	{
		return viewerFrame;
	}

	public ConverterSetups getConverterSetups()
	{
		return viewerFrame.getConverterSetups();
	}

	/**
	 * Get the {@link CacheControls} of this viewer. When adding a new source,
	 * its {@link CacheControl} can be added to the {@code CacheControls} to
	 * receive {@link CacheControl#prepareNextFrame()} from this viewer.
	 *
	 * @return the {@code CacheControls} of this viewer
	 */
	public CacheControls getCacheControls()
	{
		return cacheControls;
	}

	/**
	 * @return the {@link ViewerOptions.Values options} this viewer was constructed with.
	 */
	public ViewerOptions.Values getViewerOptions()
	{
		return optionValues;
	}

	/**
	 * @deprecated Instead {@code getViewer().state()} returns the {@link ViewerState} that can be modified directly.
	 */
	@Deprecated
	public SetupAssignments getSetupAssignments()
	{
		return setupAssignments;
	}

	public ManualTransformationEditor getManualTransformEditor()
	{
		return manualTransformationEditor;
	}

	public KeymapManager getKeymapManager()
	{
		return keymapManager;
	}

	public AppearanceManager getAppearanceManager()
	{
		return appearanceManager;
	}

	public LinkSettingsManager getLinkSettingsManager()
	{
		return linkSettingsManager;
	}

	public ResourceManager getResourceManager()
	{
		return resourceManager;
	}

	public boolean tryLoadSettings( final String xmlFilename )
	{
		proposedSettingsFile = null;
		if( xmlFilename.startsWith( "http://" ) )
		{
			// load settings.xml from the BigDataServer
			final String settings = xmlFilename + "settings";
			{
				try
				{
					loadSettings( settings );
					return true;
				}
				catch ( final FileNotFoundException e )
				{}
				catch ( final Exception e )
				{
					e.printStackTrace();
				}
			}
		}
		else if ( xmlFilename.endsWith( ".xml" ) )
		{
			final String settings = xmlFilename.substring( 0, xmlFilename.length() - ".xml".length() ) + ".settings" + ".xml";
			proposedSettingsFile = new File( settings );
			if ( proposedSettingsFile.isFile() )
			{
				try
				{
					loadSettings( settings );
					return true;
				}
				catch ( final Exception e )
				{
					e.printStackTrace();
				}
			}
		}
		return false;
	}

	public void saveSettings()
	{
		fileChooser.setSelectedFile( proposedSettingsFile );
		final int returnVal = fileChooser.showSaveDialog( null );
		if ( returnVal == JFileChooser.APPROVE_OPTION )
		{
			proposedSettingsFile = fileChooser.getSelectedFile();
			try
			{
				saveSettings( proposedSettingsFile.getCanonicalPath() );
			}
			catch ( final IOException e )
			{
				e.printStackTrace();
			}
		}
	}

	public void saveSettings( final String xmlFilename ) throws IOException
	{
		final Element root = new Element( "Settings" );
		root.addContent( viewer.stateToXml() );
		root.addContent( setupAssignments.toXml() );
		root.addContent( manualTransformation.toXml() );
		root.addContent( bookmarks.toXml() );
		final Document doc = new Document( root );
		final XMLOutputter xout = new XMLOutputter( Format.getPrettyFormat() );
		xout.output( doc, new FileWriter( xmlFilename ) );
	}

	/**
	 * If {@code options} doesn't define a {@link InputTriggerConfig}, try to
	 * load it from files in this order:
	 * <ol>
	 * <li>"bdvkeyconfig.yaml" in the current directory.
	 * <li>".bdv/bdvkeyconfig.yaml" in the user's home directory.
	 * <li>legacy "bigdataviewer.keys.properties" in current directory (will be
	 * also written to "bdvkeyconfig.yaml").
	 * </ol>
	 *
	 * @deprecated This method is no longer used internally.
	 * {@code InputTriggerConfig}s are now managed through {@link KeymapManager}.
	 */
	@Deprecated
	public static InputTriggerConfig getInputTriggerConfig( final ViewerOptions options )
	{
		InputTriggerConfig conf = options.values.getInputTriggerConfig();

		// try "bdvkeyconfig.yaml" in current directory
		if ( conf == null && new File( "bdvkeyconfig.yaml" ).isFile() )
		{
			try
			{
				conf = new InputTriggerConfig( YamlConfigIO.read( "bdvkeyconfig.yaml" ) );
			}
			catch ( final IOException e )
			{}
		}

		// try "~/.bdv/bdvkeyconfig.yaml"
		if ( conf == null )
		{
			final String fn = System.getProperty( "user.home" ) + "/.bdv/bdvkeyconfig.yaml";
			if ( new File( fn ).isFile() )
			{
				try
				{
					conf = new InputTriggerConfig( YamlConfigIO.read( fn ) );
				}
				catch ( final IOException e )
				{}
			}
		}

		if ( conf == null )
		{
			conf = new InputTriggerConfig();
		}

		return conf;
	}

	public void loadSettings()
	{
		fileChooser.setSelectedFile( proposedSettingsFile );
		final int returnVal = fileChooser.showOpenDialog( null );
		if ( returnVal == JFileChooser.APPROVE_OPTION )
		{
			proposedSettingsFile = fileChooser.getSelectedFile();
			try
			{
				loadSettings( proposedSettingsFile.getCanonicalPath() );
			}
			catch ( final Exception e )
			{
				e.printStackTrace();
			}
		}
	}

	public void loadSettings( final String xmlFilename ) throws IOException, JDOMException
	{
		final SAXBuilder sax = new SAXBuilder();
		final Document doc = sax.build( xmlFilename );
		final Element root = doc.getRootElement();
		viewer.stateFromXml( root );
		setupAssignments.restoreFromXml( root );
		manualTransformation.restoreFromXml( root );
		bookmarks.restoreFromXml( root );
		activeSourcesDialog.update();
		viewer.requestRepaint();
	}

	public void expandAndFocusCardPanel()
	{
		viewerFrame.getSplitPanel().setCollapsed( false );
		viewerFrame.getSplitPanel().getRightComponent().requestFocusInWindow();
	}

	public void collapseCardPanel()
	{
		viewerFrame.getSplitPanel().setCollapsed( true );
		viewer.requestFocusInWindow();
	}

	public static void main( final String[] args ) throws IOException, SpimDataException
	{
		if ( args.length == 0 )
			throw new IOException( "No input file selected !" );
		final String fn = args[ 0 ];
//		final String fn = "/Users/pietzsch/workspace/data/111010_weber_resave.xml";

		System.setProperty( "apple.laf.useScreenMenuBar", "true" );
//		System.setProperty( "apple.awt.application.appearance", "system" );
		UIUtils.installFlatLafInfos();

		System.out.println( "reading config files from \"" + configDir + "\"" );
		final BigDataViewer bdv = open( fn, new File( fn ).getName(), new ProgressWriterConsole(), ViewerOptions.options() );
	}
}
