package radio.yl3ask.ft8yl.ui;
/**
 * QSO log.
 *
 * @author BGY70Z/BV6LC
 * @date 2023-03-20 2025/6/16
 */

import static android.widget.AbsListView.OnScrollListener.SCROLL_STATE_IDLE;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;

import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.log.ShareLogs;
import radio.yl3ask.ft8yl.databinding.FragmentLogBinding;
import radio.yl3ask.ft8yl.grid_tracker.GridTrackerMainActivity;
import radio.yl3ask.ft8yl.html.LogHttpServer;
import radio.yl3ask.ft8yl.log.LogCallsignAdapter;
import radio.yl3ask.ft8yl.log.LogQSLAdapter;
import radio.yl3ask.ft8yl.log.OnQueryQSLCallsign;
import radio.yl3ask.ft8yl.log.OnQueryQSLRecordCallsign;
import radio.yl3ask.ft8yl.log.QSLCallsignRecord;
import radio.yl3ask.ft8yl.log.QSLRecordStr;
import radio.yl3ask.ft8yl.log.OnShareLogEvents;

import java.io.File;
import java.util.ArrayList;



import java.net.NetworkInterface; //BV6LC
import java.net.SocketException;  //BV6LC
import java.util.Enumeration;     //BV6LC
import java.net.InetAddress;      //BV6LC
import java.net.Inet4Address;     //BV6LC


/**
 * A simple {@link Fragment} subclass.
 * Use the {@link LogFragment#newInstance} factory method to
 * create an instance of this fragment.
 */
public class LogFragment extends Fragment {
    private static final String TAG = "LogFragment";
    private FragmentLogBinding binding;
    private MainViewModel mainViewModel;

    private LogCallsignAdapter logCallsignAdapter;
    private LogQSLAdapter logQSLAdapter;
    private boolean loading = false;//avoid multiple queries from scrolling
    private int lastItemPosition;
	private ShareLogsProgressDialog dialog = null;//dialog for generating the shared log
	
	//Listeners to release
	private RecyclerView.OnScrollListener scrollListener;
	private ItemTouchHelper itemTouchHelper;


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


    public static LogFragment newInstance(String param1, String param2) {
        LogFragment fragment = new LogFragment();

        return fragment;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        //mainViewModel = MainViewModel.getInstance(this);
		//mainViewModel = MainViewModel.getInstance();
		mainViewModel = new ViewModelProvider(requireActivity()).get(MainViewModel.class);

    }

    @SuppressLint({"DefaultLocale", "NotifyDataSetChanged"})
    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {
        binding = FragmentLogBinding.inflate(getLayoutInflater());

        logCallsignAdapter = new LogCallsignAdapter(requireContext(), mainViewModel);
        logQSLAdapter = new LogQSLAdapter(requireContext(), mainViewModel);
        binding.logRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));


        setShowStyle();//set display mode


        initRecyclerViewAction();//set list swipe actions


        //Statistics page button
        binding.countImageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                showCountFragment();
            }
        });

        binding.inputMycallEdit.setText(mainViewModel.queryKey);
        queryByCallsign(mainViewModel.queryKey, 0);

        mainViewModel.mutableQueryFilter.observe(getViewLifecycleOwner(), new Observer<Integer>() {
            @Override
            public void onChanged(Integer integer) {
                queryByCallsign(mainViewModel.queryKey, 0);
            }
        });

        //Filter input listener
        binding.inputMycallEdit.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence charSequence, int i, int i1, int i2) {

            }

            @Override
            public void onTextChanged(CharSequence charSequence, int i, int i1, int i2) {

            }

            @Override
            public void afterTextChanged(Editable editable) {
                mainViewModel.queryKey = editable.toString();
                queryByCallsign(mainViewModel.queryKey, 0);
            }
        });

        //Filter button
        binding.filterImageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                new FilterDialog(requireContext(), mainViewModel).show();
            }
        });

        //Export button
        binding.exportImageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
				/*
                new HelpDialog(requireContext(), requireActivity()
                            , String.format(GeneralVariables.getStringFromResource(R.string.export_info)
                            , getLocalIpAddress(), LogHttpServer.DEFAULT_PORT)
                            , false).show();
				*/
				//BV6LC
                String pin = String.format(GeneralVariables.getStringFromResource(R.string.export_pin), GeneralVariables.webPin);
                if (getLocalIp()==null) {
                    new HelpDialog(requireContext(), requireActivity()
                            , String.format(GeneralVariables.getStringFromResource(R.string.export_null)
							, getLocalIpAddress(), LogHttpServer.DEFAULT_PORT) + pin
                            ,false).show();
                }else {
                    new HelpDialog(requireContext(), requireActivity()
                            , String.format(GeneralVariables.getStringFromResource(R.string.export_info)
                            , getLocalIp(), LogHttpServer.DEFAULT_PORT) + pin
                            , false).show();
                }

            }
        });
		
		
		//Share log button
        binding.shareLogImageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                buildShareLogs();
            }
        });
		

        binding.logViewStyleimageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                mainViewModel.logListShowCallsign = !mainViewModel.logListShowCallsign;
                setShowStyle();
                queryByCallsign(binding.inputMycallEdit.getText().toString(), 0);//offset 0 means a fresh query
            }
        });

        //Locate button action
        binding.locationInMapImageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                Intent intent = new Intent(requireContext(), GridTrackerMainActivity.class);
                intent.putExtra("qslAll", mainViewModel.queryKey);
                intent.putExtra("queryFilter", mainViewModel.queryFilter);
                startActivity(intent);
            }
        });
		
		
		//If the shared log worker thread is still running, show the dialog
        if (Boolean.TRUE.equals(mainViewModel.mutableShareRunning.getValue())) {
            showShareDialog();
        }

        return binding.getRoot();
    }


    /**
     * Show the log generation dialog
     */
    private void showShareDialog() {
        mainViewModel.mutableShareRunning.setValue(true);
        dialog = new ShareLogsProgressDialog(
                //binding.getRoot().getContext()
				requireActivity()
                , mainViewModel,false);

        dialog.show();
        mainViewModel.mutableSharePosition.postValue(0);
        mainViewModel.mutableShareInfo.postValue("");
        mainViewModel.mutableShareCount.postValue(0);
    }


    /**
     * Create the shared log data file
     */
    private void buildShareLogs() {

        //Show the log generation dialog first
        showShareDialog();

        new Thread(new Runnable() {
            @Override
            public void run() {

                File adiFile = GeneralVariables.writeToTempFile(requireContext()
                        , GeneralVariables.APP_NAME
                        , ".txt"
                        , "");


                new ShareLogs().doShareLogs(requireContext(), adiFile
                        , GeneralVariables.getStringFromResource(R.string.share_logs)
                        , mainViewModel.databaseOpr.getDb()
                        , mainViewModel.queryKey
                        , mainViewModel.queryFilter
                        , adiFile
                        , false
                        , new OnShareLogEvents() {
                            @Override
                            public void onPreparing(String info) {
                                mainViewModel.mutableShareInfo.postValue(info);
                            }

                            @Override
                            public void onShareStart(int count, String info) {
                                mainViewModel.mutableSharePosition.postValue(0);
                                mainViewModel.mutableShareInfo.postValue(info);
                                mainViewModel.mutableShareRunning.postValue(true);
                                mainViewModel.mutableShareCount.postValue(count);
                            }

                            @Override
                            public boolean onShareProgress(int count, int position, String info) {
                                mainViewModel.mutableSharePosition.postValue(position);
                                mainViewModel.mutableShareInfo.postValue(info);
                                mainViewModel.mutableShareCount.postValue(count);
                                return Boolean.TRUE.equals(mainViewModel.mutableShareRunning.getValue());
                            }

                            @Override
                            public void afterGet(int count, String info) {
                                mainViewModel.mutableShareInfo.postValue(info);
                                mainViewModel.mutableShareRunning.postValue(false);
                            }

                            @Override
                            public void onShareFailed(String info) {
                                mainViewModel.mutableShareInfo.postValue(info);
                            }
                        });
            }
        }).start();
    }



    /**
     * Popup menu options
     *
     * @param item item
     * @return item
     */
    @Override
    public boolean onContextItemSelected(@NonNull MenuItem item) {
        int position = (Integer) item.getActionView().getTag();
        if (!mainViewModel.logListShowCallsign) {
            switch (item.getItemId()) {
                case 0:
                    logQSLAdapter.setRecordIsQSL(position, false);
                    logQSLAdapter.notifyItemChanged(position);
                    break;
                case 1:
                    logQSLAdapter.setRecordIsQSL(position, true);
                    logQSLAdapter.notifyItemChanged(position);
                    break;
                case 2:
                    showQrzFragment(logQSLAdapter.getRecord(position).getCall());
                    break;
                case 3:
                    Intent intent = new Intent(requireContext(), GridTrackerMainActivity.class);
                    //ArrayList<QSLRecordStr> records=new ArrayList<>();
                    //records.add(logQSLAdapter.getRecord(position));
                    intent.putExtra("qslList", logQSLAdapter.getRecord(position));
                    startActivity(intent);
                    break;

            }
        } else {
            if (item.getItemId() == 2) {
                showQrzFragment(logCallsignAdapter.getRecord(position).getCallsign());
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
            if (mainViewModel.logListShowCallsign) {
                queryByCallsign(mainViewModel.queryKey, logCallsignAdapter.getItemCount());
            } else {
                queryByCallsign(mainViewModel.queryKey, logQSLAdapter.getItemCount());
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
				if (mainViewModel.logListShowCallsign) {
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
                if (direction == ItemTouchHelper.END) {
                    if (mainViewModel.logListShowCallsign) {//showing the QSL callsign list
                        //logCallsignAdapter.notifyItemRemoved(viewHolder.getAdapterPosition());
                    } else {
                        //Delete confirmation dialog
                        AlertDialog.Builder builder = new AlertDialog.Builder(requireContext());
                        builder.setIcon(null);
                        builder.setTitle(GeneralVariables.getStringFromResource(R.string.delete_confirmation));
                        builder.setMessage(GeneralVariables.getStringFromResource(R.string.are_you_sure_delete));
                        builder.setPositiveButton(GeneralVariables.getStringFromResource(R.string.ok_confirmed)
                                , new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface dialogInterface, int i) {
                                        logQSLAdapter.deleteRecord(viewHolder.getAdapterPosition());//delete log entry
                                        logQSLAdapter.notifyItemRemoved(viewHolder.getAdapterPosition());
                                    }
                                });
                        builder.setOnCancelListener(new DialogInterface.OnCancelListener() {
                            @Override
                            public void onCancel(DialogInterface dialogInterface) {
                                logQSLAdapter.notifyDataSetChanged();
                            }
                        });
                        builder.setNegativeButton(GeneralVariables.getStringFromResource(R.string.cancel)
                                , new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface dialogInterface, int i) {
                                        logQSLAdapter.notifyDataSetChanged();
                                    }
                                }).show();

                    }
                }

                if (direction == ItemTouchHelper.START) {
                    if (mainViewModel.logListShowCallsign) {//toggle manual confirmation
                        //logCallsignAdapter.notifyItemChanged(viewHolder.getAdapterPosition());
                    } else {
                        logQSLAdapter.setRecordIsQSL(viewHolder.getAdapterPosition()
                                , !logQSLAdapter.getRecord(viewHolder.getAdapterPosition()).isQSL);
                        logQSLAdapter.notifyItemChanged(viewHolder.getAdapterPosition());
                    }
                }
            }

            //List format: callsign list
            @Override
            public int getMovementFlags(@NonNull RecyclerView recyclerView
                    , @NonNull RecyclerView.ViewHolder viewHolder) {
                int swipeFlag;
                if (mainViewModel.logListShowCallsign) {
                    swipeFlag = 0;
                } else {
                    swipeFlag = ItemTouchHelper.START | ItemTouchHelper.END;
                }
                return makeMovementFlags(0, swipeFlag);
            }

            //Draw the delete icon behind the swiped item
            Drawable delIcon = ContextCompat.getDrawable(requireActivity(), R.drawable.lucide_trash_2);
            Drawable qslIcon = ContextCompat.getDrawable(requireActivity(), R.drawable.lucide_list_checks);
            Drawable background = new ColorDrawable(Color.LTGRAY);

            @Override
            public void onChildDraw(@NonNull Canvas c, @NonNull RecyclerView recyclerView
                    , @NonNull RecyclerView.ViewHolder viewHolder, float dX, float dY
                    , int actionState, boolean isCurrentlyActive) {
                super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive);
                Drawable icon;
                View itemView = viewHolder.itemView;
                if (dX > 0) {
                    icon = delIcon;
                } else {
                    icon = qslIcon;
                }

                int iconMargin = (itemView.getHeight() - icon.getIntrinsicHeight()) / 2;
                int iconLeft, iconRight, iconTop, iconBottom;
                int backTop, backBottom, backLeft, backRight;
                backTop = itemView.getTop();
                backBottom = itemView.getBottom();
                iconTop = itemView.getTop() + (itemView.getHeight() - icon.getIntrinsicHeight()) / 2;
                iconBottom = iconTop + icon.getIntrinsicHeight();
                if (dX > 0) {
                    backLeft = itemView.getLeft();
                    backRight = itemView.getLeft() + (int) dX;
                    background.setBounds(backLeft, backTop, backRight, backBottom);
                    iconLeft = itemView.getLeft() + iconMargin;
                    iconRight = iconLeft + icon.getIntrinsicWidth();
                    icon.setBounds(iconLeft, iconTop, iconRight, iconBottom);
                } else if (dX < 0) {
                    backRight = itemView.getRight();
                    backLeft = itemView.getRight() + (int) dX;
                    background.setBounds(backLeft, backTop, backRight, backBottom);
                    iconRight = itemView.getRight() - iconMargin;
                    iconLeft = iconRight - icon.getIntrinsicWidth();
                    icon.setBounds(iconLeft, iconTop, iconRight, iconBottom);
                } else {
                    background.setBounds(0, 0, 0, 0);
                    icon.setBounds(0, 0, 0, 0);
                }
                background.draw(c);
                icon.draw(c);

            }
        }).attachToRecyclerView(binding.logRecyclerView);
    }


    /**
     * Set display mode: worked callsigns or log entries
     */
    @SuppressLint("NotifyDataSetChanged")
    private void setShowStyle() {

        if (mainViewModel.logListShowCallsign) {
            binding.logViewStyleimageButton.setImageResource(R.drawable.lucide_clipboard_pen);
            binding.logRecyclerView.setAdapter(logCallsignAdapter);
            logCallsignAdapter.notifyDataSetChanged();
            binding.locationInMapImageButton.setVisibility(View.GONE);//hide locate button
        } else {
            binding.logViewStyleimageButton.setImageResource(R.drawable.lucide_clipboard_list);
            binding.logRecyclerView.setAdapter(logQSLAdapter);
            logQSLAdapter.notifyDataSetChanged();
            binding.locationInMapImageButton.setVisibility(View.VISIBLE);//show locate button
        }

    }

    /**
     * Query the log
     *
     * @param callsign callsign
     */
    private void queryByCallsign(String callsign, int offset) {
        loading = true;//start loading
        //Two kinds of query
        if (mainViewModel.logListShowCallsign) {
            if (offset == 0) {//fresh query
                logCallsignAdapter.clearRecords();//clear records
            }

            mainViewModel.databaseOpr.getQSLCallsignsByCallsign(false, offset, callsign, mainViewModel.queryFilter
                    , new OnQueryQSLCallsign() {
                        @Override
                        public void afterQuery(ArrayList<QSLCallsignRecord> records) {
                            requireActivity().runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    logCallsignAdapter.setQSLCallsignList(records);
                                    loading = false;
                                }
                            });
                        }
                    });
        } else {
            if (offset == 0) {//fresh query
                logQSLAdapter.clearRecords();
            }
            mainViewModel.databaseOpr.getQSLRecordByCallsign(false, offset, callsign, mainViewModel.queryFilter
                    , new OnQueryQSLRecordCallsign() {
                        @Override
                        public void afterQuery(ArrayList<QSLRecordStr> records) {
                            requireActivity().runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    logQSLAdapter.setQSLList(records);
                                    loading = false;
                                }
                            });
                        }
                    });

        }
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
		// 1. Remove LiveData observer
		mainViewModel.mutableQueryFilter.removeObservers(getViewLifecycleOwner());
		mainViewModel.mutableShareRunning.removeObservers(getViewLifecycleOwner());
		mainViewModel.mutableShareInfo.removeObservers(getViewLifecycleOwner());
		mainViewModel.mutableShareCount.removeObservers(getViewLifecycleOwner());
		mainViewModel.mutableSharePosition.removeObservers(getViewLifecycleOwner());

		// 2. Remove TextWatcher (if the TextWatcher object is kept, call remove)
		binding.inputMycallEdit.addTextChangedListener(null);

		// 3. Close any open dialog
		if (dialog != null && dialog.isShowing()) {
			dialog.dismiss();
			dialog = null;
		}


		if (scrollListener != null && binding != null) {
			binding.logRecyclerView.removeOnScrollListener(scrollListener);
			scrollListener = null;
		}
		if (itemTouchHelper != null) {
			itemTouchHelper.attachToRecyclerView(null);  // detach
			itemTouchHelper = null;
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