package bdv.tools.links;

import static bdv.BigDataViewer.createConverterSetup;
import static bdv.tools.JsonUtils.asObject;
import static bdv.tools.JsonUtils.getInt;
import static bdv.tools.JsonUtils.getObject;
import static bdv.tools.links.PasteSettings.RecenterMethod.MOUSE_POS;
import static bdv.tools.links.PasteSettings.RecenterMethod.PANEL_CENTER;
import static bdv.tools.links.PasteSettings.SourceMatchingMethod.BY_INDEX;
import static bdv.tools.links.PasteSettings.SourceMatchingMethod.BY_SPEC_LOAD_MISSING;

import java.lang.reflect.Type;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.Gson;
import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonSerializationContext;
import com.google.gson.JsonSerializer;

import bdv.tools.JsonUtils;
import bdv.tools.brightness.ConverterSetup;
import bdv.tools.links.BdvPropertiesV0.SourceConverterConfig;
import bdv.tools.links.BdvPropertiesV0.SourceGroupConfig;
import bdv.tools.links.PasteSettings.RecenterMethod;
import bdv.tools.links.PasteSettings.RescaleMethod;
import bdv.viewer.AbstractViewerPanel;
import bdv.viewer.ConverterSetups;
import bdv.viewer.SourceAndConverter;
import bdv.viewer.SourceGroup;
import bdv.viewer.ViewerState;
import net.imglib2.Dimensions;
import net.imglib2.FinalDimensions;
import net.imglib2.Point;
import net.imglib2.realtransform.AffineTransform3D;
import net.imglib2.util.Cast;

public class Links
{
	private static final Logger LOG = LoggerFactory.getLogger( Links.class );

	static JsonElement copyJson(
			final AbstractViewerPanel panel,
			final ResourceManager resources )
	{
		final BdvPropertiesV0 properties = copyV0( panel, resources );
		final Gson gson = JsonUtils.gson();
		final VersionAndProperties versionAndProperties = new VersionAndProperties( 0, gson.toJsonTree( properties ) );
		return gson.toJsonTree( versionAndProperties );
	}

	/**
	 * Paste the link {@code json} into a {@code panel}.
	 * <p>
	 * The viewer transform is adjusted to the current size of the panel's
	 * display component.
	 *
	 * @throws JsonParseException
	 * 		if {@code json} is not a valid link
	 */
	static void paste(
			final JsonElement json,
			final AbstractViewerPanel panel,
			final PasteSettings pasteSettings,
			final ResourceManager resources ) throws JsonParseException
	{
		paste( json,
				panel.state(),
				panel.getConverterSetups(),
				panel.getDisplayComponent().getWidth(),
				panel.getDisplayComponent().getHeight(),
				pasteSettings,
				resources );
		panel.requestRepaint();
	}

	/**
	 * Paste the link {@code json} into a {@code state}, without requiring a
	 * viewer panel (e.g., for rendering headless).
	 * <p>
	 * The viewer transform is adjusted to a target display of size {@code width} x {@code height}
	 * (according to {@code pasteSettings.recenterMethod()} and {@code pasteSettings.rescaleMethod()}).
	 *
	 * @param json
	 * 		the link
	 * @param state
	 * 		the {@code ViewerState} to modify
	 * @param converterSetups
	 * 		the {@code ConverterSetups} for the sources in {@code state}.
	 * 		{@code ConverterSetup}s for newly loaded sources are added here.
	 * @param width
	 * 		width of the target display
	 * @param height
	 * 		height of the target display
	 * @param pasteSettings
	 * 		which parts of the link to apply, and how
	 * @param resources
	 * 		used to match sources in {@code state} to the link, and to load
	 * 		missing sources.
	 *
	 * @throws JsonParseException
	 * 		if {@code json} is not a valid link
	 */
	public static void paste(
			final JsonElement json,
			final ViewerState state,
			final ConverterSetups converterSetups,
			final int width,
			final int height,
			final PasteSettings pasteSettings,
			final ResourceManager resources ) throws JsonParseException
	{
		final Gson gson = JsonUtils.gson();
		final VersionAndProperties versionAndProperties = gson.fromJson( json, VersionAndProperties.class );
		if ( versionAndProperties.version() == 0 )
		{
			final BdvPropertiesV0 properties = gson.fromJson( versionAndProperties.properties(), BdvPropertiesV0.class );
			properties.validateDeserialized();
			pasteV0( properties, state, converterSetups, width, height, resources, pasteSettings );
		}
		else
		{
			throw new JsonParseException( "Unsupported version: " + versionAndProperties.version() );
		}
	}

	private static BdvPropertiesV0 copyV0(
			final AbstractViewerPanel panel,
			final ResourceManager resources )
	{
		final ViewerState state = panel.state();
		synchronized ( state )
		{
			final Dimensions panelsize = new FinalDimensions(
					panel.getDisplayComponent().getWidth(),
					panel.getDisplayComponent().getHeight() );
			final Point mouse = new Point( 2 );
			panel.getMouseCoordinates( mouse );
			return new BdvPropertiesV0( state, panel.getConverterSetups(), panelsize, mouse, resources );
		}
	}

	private static void pasteV0(
			final BdvPropertiesV0 properties,
			final ViewerState state,
			final ConverterSetups converterSetups,
			final int width,
			final int height,
			final ResourceManager resources,
			final PasteSettings pasteSettings )
	{
		synchronized ( state )
		{
			if ( pasteSettings.pasteViewerTransform() )
			{
				final AffineTransform3D transform = adjustedViewerTransform(
						properties, width, height,
						pasteSettings.recenterMethod(),
						pasteSettings.rescaleMethod() );
				state.setViewerTransform( transform );
			}

			final int[] sourceMapping = getSourceMapping(
					pasteSettings.sourceMatchingMethod(),
					properties.sourceSpecs(),
					properties.converterConfigs(),
					state, converterSetups, resources );

			// When loading sources from the link, also extend the number of timepoints
			if ( pasteSettings.sourceMatchingMethod() == BY_SPEC_LOAD_MISSING )
			{
				state.setNumTimepoints( Math.max( state.getNumTimepoints(), properties.numTimepoints() ) );
			}

			if ( pasteSettings.pasteCurrentTimepoint() )
			{
				try
				{
					state.setCurrentTimepoint( properties.timepoint() );
				}
				catch ( IllegalArgumentException ignored )
				{
					// NB: state doesn't have the requested timepoint. ignore for now.
				}
			}

			if ( pasteSettings.pasteSourceConfigs() )
			{
				setSourceConfigs( sourceMapping, properties.sourceConfigs(), state.getSources(), resources );
			}

			if ( pasteSettings.pasteDisplayMode() )
			{
				state.setDisplayMode( properties.displaymode() );
			}

			if ( pasteSettings.pasteInterpolation() )
			{
				state.setInterpolation( properties.interpolation() );
			}
			if ( pasteSettings.pasteConverterConfigs() )
			{
				setConverterConfigs( sourceMapping, properties.converterConfigs(), state.getSources(), converterSetups );
			}
			if ( pasteSettings.pasteSourceVisibility() )
			{
				setSourceVisibility( sourceMapping, properties.currentSourceIndex(), properties.activeSourceIndices(), state );

				// TODO: This could be behind another pasteSettings flag?
				final int[] groupMapping = getGroupMapping(
						properties.groupConfigs(),
						sourceMapping,
						state );
				setGroupVisibility( groupMapping, properties.currentGroupIndex(), properties.activeGroupIndices(), state );
			}
		}
	}

	/**
	 * Match {@code specs} to sources in the {@code ViewerState}.
	 * <p>
	 * The returned {@code int[] mapping} maps from {@code specs} to {@code state.getSources()}.
	 * For each {@code ResourceSpec} {specs.get(i)}, {@code mapping[i]} is the index of the corresponding source in {@code state.getSources()}.
	 * For an unmatched spec, {@code mapping[i] < 0}.
	 * <p>
	 * If {@code method == BY_SPEC_LOAD_MISSING}, try to load initially unmatched specs as new sources into {@code ViewerState}.
	 *
	 * @param method
	 * 		how to match specs to sources
	 * @param specs
	 * 		list of {@code ResourceSpec} to match
	 * @param converterConfigs
	 * 		list of {@code SourceConverterConfig} (index corresponds to {@code specs}) that provides the setupId for newly loaded sources
	 * @param state
	 * 		the ViewerState containing the sources
	 * @param converterSetups
	 * 		if unmatched sources are loaded, create {@code ConverterSetup} for each newly loaded source here
	 * @param resources
	 * 		the ResourceManager that provides {@code SourceAndConverter} for a {@code ResourceSpec}
	 *
	 * @return a mapping from index in {@code specs} to index in {@code state.getSources()}
	 */
	private static int[] getSourceMapping(
			final PasteSettings.SourceMatchingMethod method,
			final List< ResourceSpec< ? > > specs,
			final List< SourceConverterConfig > converterConfigs,
			final ViewerState state,
			final ConverterSetups converterSetups,
			final ResourceManager resources )
	{
		final int[] sourceMapping = matchSources( method, specs, state.getSources(), resources );
		if ( method == BY_SPEC_LOAD_MISSING )
			loadUnmatchedSources( sourceMapping, specs, converterConfigs, state, converterSetups, resources );
		return sourceMapping;
	}

	// return a mapping from index i in specs to index j in sources
	// (j==-1 if no source matches the spec at i)
	private static int[] matchSources(
			final PasteSettings.SourceMatchingMethod method,
			final List< ResourceSpec< ? > > specs,
			final List< SourceAndConverter< ? > > sources,
			final ResourceManager resources )
	{
		final int[] matches = new int[ specs.size() ];
		if ( method == BY_INDEX )
		{
			final int numSources = sources.size();
			Arrays.setAll( matches, i -> i < numSources ? i : -1 );
		}
		else
		{
			for ( int i = 0; i < specs.size(); i++ )
			{
				final SourceAndConverter< ? > soc = Cast.unchecked( resources.getResource( specs.get( i ) ) );
				matches[ i ] = sources.indexOf( soc );
			}
		}
		return matches;
	}

	private static void loadUnmatchedSources(
			final int[] sourceMapping,
			final List< ResourceSpec< ? > > specs,
			final List< SourceConverterConfig > converterConfigs,
			final ViewerState state,
			final ConverterSetups converterSetups,
			final ResourceManager resources )
	{
		for ( int i = 0; i < sourceMapping.length; i++ )
		{
			if ( sourceMapping[ i ] < 0 )
			{
				final ResourceSpec< SourceAndConverter< ? > > spec = Cast.unchecked( specs.get( i ) );
				try
				{
					final SourceAndConverter< ? > soc = resources.
							getOrCreateResource( spec );
					final SourceConverterConfig config = converterConfigs.get( i );
					final int setupId = config == null ? 0 : config.id();
					final ConverterSetup setup = createConverterSetup( soc, setupId );
					converterSetups.put( soc, setup );
					state.addSource( soc );
					sourceMapping[ i ] = state.getSources().indexOf( soc );
				}
				catch ( final ResourceCreationException e )
				{
					LOG.debug( "Couldn't load resource.", e );
				}
			}
		}
	}

	/**
	 * Match {@code configs} to groups in the {@code ViewerState}, and re-populate matched groups to contain the configured sources.
	 * <p>
	 * The returned {@code int[] mapping} maps from {@code configs} to {@code state.getGroups()}.
	 * For each {@code SourceGroupConfig} {configs.get(i)}, {@code mapping[i]} is the index of the corresponding group in {@code state.getGroups()}.
	 * <p>
	 * For {@code configs} that cannot be matched by name, new groups are added to the {@code ViewerState}.
	 *
	 * @param configs list of {@code SourceGroupConfig} to match
	 * @param sourceMapping maps source indices occurring in {@code SourceGroupConfig} to sources in the {@code ViewerState}
	 * @param state the ViewerState containing the sources and groups
	 * @return a mapping from index in {@code configs} to index in {@code state.getGroups()}
	 */
	private static int[] getGroupMapping(
			final List< SourceGroupConfig > configs,
			final int[] sourceMapping,
			final ViewerState state )
	{
		final int[] groupMapping = matchGroups( configs, state );
		createUnmatchedGroups( groupMapping, configs, state );
		setGroupMembers( sourceMapping, groupMapping, configs, state );
		return groupMapping;
	}

	private static int[] matchGroups(
			final List< SourceGroupConfig > configs,
			final ViewerState state )
	{
		// existing groups by name, in order of appearance (HashMap allows null key for collecting unnamed SourceGroups)
		final Map< String, Deque< SourceGroup > > byName = new HashMap<>();
		for ( final SourceGroup group : state.getGroups() )
			byName.computeIfAbsent( state.getGroupName( group ), k -> new ArrayDeque<>() ).add( group );

		final int[] matches = new int[ configs.size() ];
		for ( int i = 0; i < configs.size(); i++ )
		{
			final Deque< SourceGroup > candidates = byName.get( configs.get( i ).name() );
			final SourceGroup group = candidates == null ? null : candidates.poll();
			matches[ i ] = group == null ? -1 : state.getGroups().indexOf( group );
		}

		return matches;
	}

	private static void createUnmatchedGroups(
			final int[] groupMapping,
			final List< SourceGroupConfig > configs,
			final ViewerState state )
	{
		for ( int i = 0; i < groupMapping.length; i++ )
		{
			if ( groupMapping[ i ] < 0 )
			{
				final SourceGroupConfig config = configs.get( i );
				final SourceGroup group = new SourceGroup();
				state.addGroup( group );
				state.setGroupName( group, config.name() );
				groupMapping[ i ] = state.getGroups().indexOf( group );
			}
		}
	}

	private static void setGroupMembers(
			final int[] sourceMapping,
			final int[] groupMapping,
			final List< SourceGroupConfig > configs,
			final ViewerState state )
	{
		for ( int i = 0; i < groupMapping.length; i++ )
		{
			if ( groupMapping[ i ] < 0 )
				continue;

			final SourceGroup group = state.getGroups().get( groupMapping[ i ] );
			final SourceGroupConfig config = configs.get( i );

			// Add/remove sources to group to match groupConfig
			final List< SourceAndConverter< ? > > sourcesToRemove = new ArrayList<>( state.getSourcesInGroup( group ) );
			final List< SourceAndConverter< ? > > sourcesToAdd = new ArrayList<>();
			for ( final int s : config.sources() )
			{
				if ( s < 0 || s >= sourceMapping.length || sourceMapping[ s ] < 0 )
					continue;
				final SourceAndConverter< ? > source = state.getSources().get( sourceMapping[ s ] );
				if ( !sourcesToRemove.remove( source ) )
					sourcesToAdd.add( source );
			}
			state.removeSourcesFromGroup( sourcesToRemove, group );
			state.addSourcesToGroup( sourcesToAdd, group );
		}
	}

	private static void setSourceConfigs(
			final int[] sourceMapping,
			final List< ResourceConfig > configs,
			final List< SourceAndConverter< ? > > sources,
			final ResourceManager resources )
	{
		for ( int i = 0; i < sourceMapping.length; i++ )
		{
			if ( sourceMapping[ i ] >= 0 )
			{
				final SourceAndConverter< ? > soc = sources.get( sourceMapping[ i ] );
				final ResourceSpec< ? > spec = resources.getResourceSpec( soc );
				configs.get( i ).apply( spec, resources );
			}
		}
	}

	// apply display range and color settings to matched sources
	// sourceMapping[i]==j --> converterConfigs[i] corresponds to sources[j]
	private static void setConverterConfigs(
			final int[] sourceMapping,
			final List< SourceConverterConfig > converterConfigs,
			final List< SourceAndConverter< ? > > sources,
			final ConverterSetups converterSetups )
	{
		for ( int i = 0; i < sourceMapping.length; i++ )
		{
			if ( sourceMapping[ i ] >= 0 )
			{
				final SourceConverterConfig config = converterConfigs.get( i );
				if ( config != null )
				{
					final SourceAndConverter< ? > soc = sources.get( sourceMapping[ i ] );
					final ConverterSetup setup = converterSetups.getConverterSetup( soc );
					if ( setup != null )
					{
						converterSetups.getBounds().setBounds( setup, config.bounds() );
						setup.setDisplayRange( config.rangeMin(), config.rangeMax() );
						setup.setColor( config.color() );
					}
				}
			}
		}
	}

	private static void setSourceVisibility(
			final int[] sourceMapping,
			final int currentSourceIndex,
			final int[] activeSourceIndices,
			final ViewerState state )
	{
		final List< SourceAndConverter< ? > > sources = state.getSources();
		for ( int i = 0; i < sourceMapping.length; i++ )
		{
			if ( sourceMapping[ i ] >= 0 )
			{
				final SourceAndConverter< ? > soc = sources.get( sourceMapping[ i ] );
				state.setSourceActive( soc, contains( activeSourceIndices, i ) );
				if ( currentSourceIndex == i )
					state.setCurrentSource( soc );
			}
		}
	}

	private static void setGroupVisibility(
			final int[] groupMapping,
			final int currentGroupIndex,
			final int[] activeGroupIndices,
			final ViewerState state )
	{
		final List< SourceGroup > groups = state.getGroups();
		for ( int i = 0; i < groupMapping.length; i++ )
		{
			if ( groupMapping[ i ] >= 0 )
			{
				final SourceGroup group = groups.get( groupMapping[ i ] );
				state.setGroupActive( group, contains( activeGroupIndices, i ) );
				if ( currentGroupIndex == i )
					state.setCurrentGroup( group );
			}
		}
	}

	private static boolean contains( int[] elements, int element )
	{
		for ( int e : elements )
			if ( e == element )
				return true;
		return false;
	}

	private static AffineTransform3D adjustedViewerTransform(
			final BdvPropertiesV0 properties,
			final int panelWidth,
			final int panelHeight,
			final RecenterMethod recenterMethod,
			final RescaleMethod rescaleMethod )
	{
		// take the transform from properties
		AffineTransform3D t = properties.transform();

		if ( recenterMethod == PANEL_CENTER )
		{
			// shift it to the center of the panel that it was copied from
			final double sx = ( properties.panelsize().dimension( 0 ) - 1 ) / 2.0;
			final double sy = ( properties.panelsize().dimension( 1 ) - 1 ) / 2.0;
			t = shift( t, sx, sy );
		}
		else if ( recenterMethod == MOUSE_POS )
		{
			// shift it to the mouse position when it was copied
			final long sx = properties.mousepos().getLongPosition( 0 );
			final long sy = properties.mousepos().getLongPosition( 1 );
			t = shift( t, sx, sy );
		}

		final boolean hasPanelSize = properties.panelsize().dimension( 0 ) > 0 && properties.panelsize().dimension( 1 ) > 0;
		if ( rescaleMethod != RescaleMethod.NONE && hasPanelSize )
		{
			// scale factors to fit panel width and height
			final double scaleX = ( double ) panelWidth / properties.panelsize().dimension( 0 );
			final double scaleY = ( double ) panelHeight / properties.panelsize().dimension( 1 );
			final double scale = ( rescaleMethod == RescaleMethod.FIT_PANEL )
					? Math.min( scaleX, scaleY )
					: Math.max( scaleX, scaleY );
			t.scale( scale );
		}

		if ( recenterMethod != RecenterMethod.NONE )
		{
			// shift it back to the top-left corner of the panel we want to paste it into
			t = shift( t, -( panelWidth - 1 ) / 2.0, -( panelHeight - 1 ) / 2.0 );
		}

		return t;
	}

	/**
	 * Shift world-to-screen transform by (sx,sy) in screen coordinates.
	 * <p>
	 * For example, with (sx,sy) = (windowWidth/2, windowHeight/2), this make
	 * the viewer transform obtained from {@code ViewerState} relative to the
	 * window center instead of relative to the top-left corner.
	 */
	private static AffineTransform3D shift( final AffineTransform3D transform, final double sx, final double sy )
	{
		final AffineTransform3D t = new AffineTransform3D();
		t.set( transform );
		t.set( t.get( 0, 3 ) - sx, 0, 3 );
		t.set( t.get( 1, 3 ) - sy, 1, 3 );
		return t;
	}

	static class VersionAndProperties
	{
		private final int version;

		private final JsonElement properties;

		VersionAndProperties( int version, JsonElement properties )
		{
			this.version = version;
			this.properties = properties;
		}

		public int version()
		{
			return version;
		}

		public JsonElement properties()
		{
			return properties;
		}

		@JsonUtils.JsonIo( jsonType = "VersionAndProperties", type = VersionAndProperties.class )
		public static class Adapter implements JsonDeserializer< VersionAndProperties >, JsonSerializer< VersionAndProperties >
		{
			@Override
			public VersionAndProperties deserialize(
					final JsonElement json,
					final Type typeOfT,
					final JsonDeserializationContext context ) throws JsonParseException
			{
				final JsonObject bdv = getObject( asObject( json ), "bdv" );
				final int version = getInt( bdv, "version" );
				final JsonObject properties = getObject( bdv, "properties" );
				return new VersionAndProperties( version, properties );
			}

			@Override
			public JsonElement serialize(
					final VersionAndProperties src,
					final Type typeOfSrc,
					final JsonSerializationContext context )
			{
				final JsonObject bdv = new JsonObject();
				bdv.addProperty( "version", src.version );
				bdv.add( "properties", src.properties );
				final JsonObject obj = new JsonObject();
				obj.add( "bdv", bdv );
				return obj;
			}
		}
	}
}

