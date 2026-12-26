package radio.yl3ask.ft8yl.ui;
/**
 * QSO log.
 *
 * @author BGY70Z/BV6LC
 * @date 2023-03-20 2025/6/16
 */

import static android.widget.AbsListView.OnScrollListener.SCROLL_STATE_IDLE;

import radio.yl3ask.ft8yl.database.DatabaseWork;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import radio.yl3ask.ft8yl.RadioSession;

import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainActivity;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.log.ShareLogs;
import radio.yl3ask.ft8yl.databinding.FragmentLogBinding;
import radio.yl3ask.ft8yl.html.LogHttpServer;
import radio.yl3ask.ft8yl.log.LogCallsignAdapter;
import radio.yl3ask.ft8yl.log.LogQSLAdapter;
import radio.yl3ask.ft8yl.log.LogRow;
import radio.yl3ask.ft8yl.log.QSLCallsignRecord;
import radio.yl3ask.ft8yl.log.QSLRecordStr;




import java.net.NetworkInterface; //BV6LC
import java.net.SocketException;  //BV6LC
import java.util.Enumeration;     //BV6LC
import java.net.InetAddress;      //BV6LC
import java.net.Inet4Address;     //BV6LC


/**
 * The log tab: QSOs or callsigns, with search, export and import.
 */
public class LogFragment extends Fragment {
    private static final String TAG = "LogFragment";
    private FragmentLogBinding binding;
    private MainViewModel mainViewModel;
    private LogViewModel logModel;

    private LogCallsignAdapter logCallsignAdapter;
    private LogQSLAdapter logQSLAdapter;
    private boolean loading = false;//avoid multiple queries from scrolling
    private int lastItemPosition;
	private ShareLogsProgressDialog dialog = null;//dialog for generating the shared log
	
	//Listeners to release
	private RecyclerView.OnScrollListener scrollListener;


	//BV6LC get local IP

	public String getLocalIpAddress() {
    try {
        for (Enumeration<NetworkInterface> en = NetworkInterface.getNetworkInterfaces(); en.hasMoreElements();) {
            NetworkInterface intf = en.nextElement();
            for (Enumeration<InetAddress> enumIpAddr = intf.getInetAddresses(); enumIpAddr.hasMoreElements();) {
                InetAddress inetAddress = enumIpAddr.nextElement();
                if (!inetAddress.isLoopbackAddress() && inetAddress instanceof Inet4Address) {
                    return inetAddress.getHostAddress();
                }
            }
        }
    } catch (SocketException ex) {
        //Log.e("IP Address", ex.toString());
    }
    return null;
}






    public LogFragment() {
        // Required empty public constructor
    }


    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        //mainViewModel = MainViewModel.getInstance(this);
		//mainViewModel = MainViewModel.getInstance();
		mainViewModel = RadioSession.host(this);
		logModel = new androidx.lifecycle.ViewModelProvider(requireActivity()).get(LogViewModel.class);

    }

    @SuppressLint({"DefaultLocale", "NotifyDataSetChanged"})
    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {
        binding = FragmentLogBinding.inflate(getLayoutInflater());

        logCallsignAdapter = new LogCallsignAdapter(requireContext(), mainViewModel);
        logQSLAdapter = new LogQSLAdapter(requireContext(), mainViewModel);
        binding.logRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        EmptyLogo.behind(binding.logRecyclerView, () -> !loading);


        setShowStyle();//set display mode


        initRecyclerViewAction();//set list swipe actions


        binding.logRecyclerView.addItemDecoration(new GroupHeaderDecoration());
        buildListChoice();
        binding.logSearchEdit.setText(logModel.getCurrent().key);
        showSearch(!logModel.getCurrent().key.isEmpty());
        // Any change of key, filter or list style runs a fresh query.
        StateFlows.observe(getViewLifecycleOwner(), logModel.getQueries(), query -> {
            setShowStyle();
            renderFilter(query.filter);
            count();
            queryByCallsign(query.key, 0);
        });
        StateFlows.observe(getViewLifecycleOwner(), logModel.getExported(), file -> {
            if (file == null) return;
            logModel.shared(file);
            ShareLogs.openChooser(requireContext(), file, GeneralVariables.getStringFromResource(R.string.share_logs));
        });

        //Filter input listener
        binding.logSearchEdit.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence charSequence, int i, int i1, int i2) {

            }

            @Override
            public void onTextChanged(CharSequence charSequence, int i, int i1, int i2) {

            }

            @Override
            public void afterTextChanged(Editable editable) {
                logModel.search(editable.toString());
            }
        });

        binding.logSearchButton.setOnClickListener(view -> {
            boolean open = binding.logSearchField.getVisibility() != View.VISIBLE;
            showSearch(open);
            InputMethodManager keyboard = requireContext().getSystemService(InputMethodManager.class);
            if (open) {
                binding.logSearchEdit.requestFocus();
                keyboard.showSoftInput(binding.logSearchEdit, 0);
            } else {
                binding.logSearchEdit.setText("");
                keyboard.hideSoftInputFromWindow(binding.logSearchEdit.getWindowToken(), 0);
            }
        });
        binding.filterImageButton.setOnClickListener(this::showFilterMenu);
        binding.logMoreButton.setOnClickListener(this::showMoreMenu);

        //Locate button action
        binding.locationInMapImageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                mainViewModel.mapFocus.showLogs(logModel.getCurrent().key, logModel.getCurrent().filter);
                ((MainActivity) requireActivity()).openTab(R.id.menu_nav_map);
            }
        });
		
		
		//If the shared log worker thread is still running, show the dialog
        if (logModel.getExport().getProgress().getValue().running) showShareDialog();

        return binding.getRoot();
    }


    /** The search field takes the summary's place while it is open. */
    private void showSearch(boolean open) {
        binding.logSearchField.setVisibility(open ? View.VISIBLE : View.GONE);
        binding.logSummary.setVisibility(open ? View.GONE : View.VISIBLE);
        binding.logSearchButton.setImageResource(open ? R.drawable.lucide_x : R.drawable.lucide_search);
        binding.logSearchButton.setContentDescription(getString(open ? R.string.log_search_close : R.string.log_search));
    }

    private static final int[] FILTERS = {R.string.filter_all, R.string.filter_is_qsl, R.string.filter_none_qsl};

    /** The icon's colour shows an active filter even while the search covers its name. */
    private void renderFilter(int filter) {
        binding.logFilterText.setText(FILTERS[filter]);
        binding.filterImageButton.setImageTintList(filter == 0 ? null
                : android.content.res.ColorStateList.valueOf(requireContext().getColor(R.color.ui_accent)));
    }

    private void showFilterMenu(View anchor) {
        PopupMenu menu = new PopupMenu(requireContext(), anchor);
        for (int i = 0; i < FILTERS.length; i++) menu.getMenu().add(0, i, i, FILTERS[i]);
        menu.getMenu().setGroupCheckable(0, true, true);
        menu.getMenu().getItem(logModel.getCurrent().filter).setChecked(true);
        menu.setOnMenuItemClickListener(item -> {
            logModel.setFilter(item.getItemId());
            return true;
        });
        menu.show();
    }

    private void showMoreMenu(View anchor) {
        PopupMenu menu = new PopupMenu(requireContext(), anchor);
        menu.getMenu().add(R.string.statistical).setOnMenuItemClickListener(item -> {
            showCountFragment();
            return true;
        });
        menu.getMenu().add(R.string.share_logs).setOnMenuItemClickListener(item -> {
            buildShareLogs();
            return true;
        });
        menu.getMenu().add(R.string.export).setOnMenuItemClickListener(item -> {
            showExportHelp();
            return true;
        });
        menu.show();
    }

    /** Where a browser finds the log, to export or import it. */
    private void showExportHelp() {
        String address = getLocalIp();
        String text = address == null
                ? String.format(getString(R.string.export_null), getLocalIpAddress(), LogHttpServer.DEFAULT_PORT)
                : String.format(getString(R.string.export_info), address, LogHttpServer.DEFAULT_PORT);
        new HelpDialog(requireContext(), requireActivity(),
                text + String.format(getString(R.string.export_pin), GeneralVariables.webPin), false).show();
    }

    private void buildListChoice() {
        listChoice = ShelfSegments.make(requireContext(), java.util.Arrays.asList(
                getString(R.string.log_contacts, 0), getString(R.string.log_callsigns, 0)),
                logModel.getCurrent().showCallsigns ? 1 : 0, java.util.Arrays.asList(true, true),
                choice -> logModel.setShowCallsigns(choice == 1));
        ShelfSegments.tighten(listChoice);
        binding.listFilter.addView(listChoice, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.CENTER));
    }

    /** Only the labels change with new counts: rebuilding the buttons could lose a tap. */
    private void count() {
        if (counting != null) counting.cancel();
        LogViewModel.Query query = logModel.getCurrent();
        counting = mainViewModel.databaseOpr.countLog(query.key, query.filter, counts -> {
            binding.logTotal.setText(getString(R.string.qso_count, counts[0]));
            ((TextView) listChoice.getChildAt(0)).setText(getString(R.string.log_contacts, counts[1]));
            ((TextView) listChoice.getChildAt(1)).setText(getString(R.string.log_callsigns, counts[2]));
        }, DatabaseWork::report);
    }

    /** Show the export's progress; it keeps running if the screen goes away. */
    private void showShareDialog() {
        dialog = new ShareLogsProgressDialog(requireActivity(), logModel.getExport(), false);
        dialog.show();
    }

    /** Export the shown logs; a second tap while one runs only shows its progress. */
    private void buildShareLogs() {
        logModel.share();
        showShareDialog();
    }



    /**
     * Popup menu options
     *
     * @param item item
     * @return item
     */
    @Override
    public boolean onContextItemSelected(@NonNull MenuItem item) {
        Object picked = item.getActionView() == null ? null : item.getActionView().getTag();
        if (picked instanceof QSLCallsignRecord) {
            if (item.getItemId() == 2) showQrzFragment(((QSLCallsignRecord) picked).getCallsign());
        } else if (picked instanceof QSLRecordStr) {
            QSLRecordStr record = (QSLRecordStr) picked;
            switch (item.getItemId()) {
                case 0:
                    logQSLAdapter.setConfirmed(record, false);
                    count();
                    break;
                case 1:
                    logQSLAdapter.setConfirmed(record, true);
                    count();
                    break;
                case 2:
                    showQrzFragment(record.getCall());
                    break;
                case 3:
                    mainViewModel.mapFocus.showContact(record);
                    ((MainActivity) requireActivity()).openTab(R.id.menu_nav_map);
                    break;
            }
        }

        return super.onContextItemSelected(item);
    }

    private void loadQueryData(RecyclerView recyclerView) {
//        if ((!loading)&&(recyclerView.computeVerticalScrollRange()
//                - recyclerView.computeVerticalScrollExtent()
//                - recyclerView.computeVerticalScrollOffset() < 100)) {
        if ((!loading)) {
            //ToastMessage.show("Query");
            if (logModel.getCurrent().showCallsigns) {
                queryByCallsign(logModel.getCurrent().key, logCallsignAdapter.getItemCount());
            } else {
                queryByCallsign(logModel.getCurrent().key, logQSLAdapter.getItemCount());
            }
        }
    }

    /**
     * Set list swipe actions
     */
    private void initRecyclerViewAction() {
		
		
		scrollListener = new RecyclerView.OnScrollListener() {
			@Override
			public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState) {
				super.onScrollStateChanged(recyclerView, newState);

				int itemCount;
				if (logModel.getCurrent().showCallsigns) {
					itemCount = logCallsignAdapter.getItemCount();
				} else {
					itemCount = logQSLAdapter.getItemCount();
				}
				if (newState == SCROLL_STATE_IDLE &&
						lastItemPosition == itemCount) {
					loadQueryData(recyclerView);
				}
			}

			@Override
			public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
				super.onScrolled(recyclerView, dx, dy);
				RecyclerView.LayoutManager layoutManager = recyclerView.getLayoutManager();
				if (layoutManager instanceof LinearLayoutManager) {
					LinearLayoutManager manager = (LinearLayoutManager) layoutManager;
					int firstVisibleItem = manager.findFirstVisibleItemPosition();
					int l = manager.findLastCompletelyVisibleItemPosition();
					lastItemPosition = firstVisibleItem + (l - firstVisibleItem) + 1;
				}
			}
		};
		
		
		
		
		
		binding.logRecyclerView.addOnScrollListener(scrollListener);

        new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(ItemTouchHelper.ANIMATION_TYPE_DRAG
                , ItemTouchHelper.END | ItemTouchHelper.START) {
            @Override
            public boolean onMove(@NonNull RecyclerView recyclerView
                    , @NonNull RecyclerView.ViewHolder viewHolder
                    , @NonNull RecyclerView.ViewHolder target) {
                return false;
            }

            @SuppressLint("NotifyDataSetChanged")
            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
                // The callsign list has no swipes, see getMovementFlags.
                int position = viewHolder.getBindingAdapterPosition();
                if (position == RecyclerView.NO_POSITION) return;
                QSLRecordStr record = logQSLAdapter.getRecord(position);
                if (direction == ItemTouchHelper.START) {
                    logQSLAdapter.setConfirmed(record, !record.isQSL);
                    count();
                    return;
                }
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                        .setTitle(R.string.delete_confirmation)
                        .setMessage(R.string.are_you_sure_delete)
                        .setPositiveButton(R.string.ok_confirmed, (question, which) -> {
                            logQSLAdapter.delete(record);
                            count();
                        })
                        .setNegativeButton(R.string.cancel, (question, which) -> logQSLAdapter.notifyDataSetChanged())
                        .setOnCancelListener(question -> logQSLAdapter.notifyDataSetChanged())
                        .show();
            }

            //List format: callsign list
            @Override
            public int getMovementFlags(@NonNull RecyclerView recyclerView
                    , @NonNull RecyclerView.ViewHolder viewHolder) {
                int swipeFlag;
                if (logModel.getCurrent().showCallsigns) {
                    swipeFlag = 0;
                } else {
                    swipeFlag = ItemTouchHelper.START | ItemTouchHelper.END;
                }
                return makeMovementFlags(0, swipeFlag);
            }

            @Override
            public void onChildDraw(@NonNull Canvas c, @NonNull RecyclerView recyclerView
                    , @NonNull RecyclerView.ViewHolder viewHolder, float dX, float dY
                    , int actionState, boolean isCurrentlyActive) {
                super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive);
                (dX > 0 ? SwipeActionRenderer.DELETE : SwipeActionRenderer.CONFIRM)
                        .draw(c, recyclerView.getContext(), viewHolder.itemView, ((LogRow) viewHolder).card, dX);
            }
        }).attachToRecyclerView(binding.logRecyclerView);
    }


    /**
     * Set display mode: worked callsigns or log entries
     */
    @SuppressLint("NotifyDataSetChanged")
    private void setShowStyle() {

        boolean callsigns = logModel.getCurrent().showCallsigns;
        RecyclerView.Adapter<?> shown = callsigns ? logCallsignAdapter : logQSLAdapter;
        binding.logRecyclerView.setAdapter(shown);
        shown.notifyDataSetChanged();
        // Only contacts have reports and a place on the map.
        binding.logSentHeader.setVisibility(callsigns ? View.INVISIBLE : View.VISIBLE);
        binding.logRcvdHeader.setVisibility(callsigns ? View.INVISIBLE : View.VISIBLE);
        binding.locationInMapImageButton.setVisibility(callsigns ? View.GONE : View.VISIBLE);
    }

    /**
     * Query the log
     *
     * @param callsign callsign
     */
    private void queryByCallsign(String callsign, int offset) {
        if (page != null) page.cancel();
        loading = true;
        int filter = logModel.getCurrent().filter;
        if (logModel.getCurrent().showCallsigns) {
            if (offset == 0) logCallsignAdapter.clearRecords();
            page = mainViewModel.databaseOpr.getQSLCallsignsByCallsign(false, offset, callsign, filter,
                    records -> {
                        logCallsignAdapter.setQSLCallsignList(records);
                        loading = false;
                    }, this::queryFailed);
        } else {
            if (offset == 0) logQSLAdapter.clearRecords();
            page = mainViewModel.databaseOpr.getQSLRecordByCallsign(false, offset, callsign, filter,
                    records -> {
                        logQSLAdapter.setQSLList(records);
                        loading = false;
                    }, this::queryFailed);
        }
    }

    private DatabaseWork.Request page, counting;
    private com.google.android.material.button.MaterialButtonToggleGroup listChoice;

    private void queryFailed(RuntimeException error) {
        loading = false;
        DatabaseWork.report(error);
    }

    /**
     * Show the statistics page
     */
    private void showCountFragment() {
        //Fragment navigation
        NavHostFragment navHostFragment = (NavHostFragment) requireActivity()
                .getSupportFragmentManager().findFragmentById(R.id.fragmentContainerView);
        assert navHostFragment != null;//assert not null
        navHostFragment.getNavController().navigate(R.id.countFragment);
        ;

    }

    /**
     * Show the QRZ lookup screen
     *
     * @param callsign callsign
     */
    private void showQrzFragment(String callsign) {
        NavHostFragment navHostFragment = (NavHostFragment) requireActivity()
                .getSupportFragmentManager().findFragmentById(R.id.fragmentContainerView);
        assert navHostFragment != null;//assert not null
        Bundle bundle = new Bundle();
        bundle.putString(QRZ_Fragment.CALLSIGN_PARAM, callsign);
        navHostFragment.getNavController().navigate(R.id.QRZ_Fragment, bundle);
    }


    /**
     * Get the device IP address
     *
     * @return IP address
     */
    @Nullable
    private String getLocalIp() {
        WifiManager wifiManager = (WifiManager) requireContext().getApplicationContext()
                .getSystemService(Context.WIFI_SERVICE);
        WifiInfo wifiInfo = wifiManager.getConnectionInfo();
        int ipAddress = wifiInfo.getIpAddress();
        if (ipAddress == 0) {
            return null;
        }
        return ((ipAddress & 0xff) + "." + (ipAddress >> 8 & 0xff) + "." + (ipAddress >> 16 & 0xff)
                + "." + (ipAddress >> 24 & 0xff));
    }
	
	@Override // release resources
	public void onDestroyView() {
        if (page != null) page.cancel();
        if (counting != null) counting.cancel();
        page = counting = null;
        listChoice = null;
        loading = false;
		// Close any open dialog
		if (dialog != null && dialog.isShowing()) {
			dialog.dismiss();
			dialog = null;
		}


		if (scrollListener != null && binding != null) {
			binding.logRecyclerView.removeOnScrollListener(scrollListener);
			scrollListener = null;
		}
		// Remove Adapter to avoid holding the Context
		if (binding != null) {
			binding.logRecyclerView.setAdapter(null);
		}





		// 4. Release binding
		binding = null;

		super.onDestroyView();
	}
	
	
	
	
	
	
}