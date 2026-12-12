package radio.yl3ask.ft8yl.ui;
/**
 * Message list adapter, used by the decode, calling and grid tracker screens.
 * Each cycle gets a different background; there are 4 background colors.
 * @author BGY70Z
 * @date 2023-03-20
 * @date 2025-11-11 BV6LC
 * Message list display
 */

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Paint;
import android.view.ContextMenu;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.recyclerview.widget.RecyclerView;

import android.view.GestureDetector;
import android.view.MotionEvent;


import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.maidenhead.MaidenheadGrid;
import radio.yl3ask.ft8yl.rigs.BaseRigOperation;
import radio.yl3ask.ft8yl.timer.UtcTimer;

import radio.yl3ask.ft8yl.callsign.OnAfterQueryCallsignLocation;
import radio.yl3ask.ft8yl.callsign.CallsignInfo;

import java.util.ArrayList;

//import android.util.Log; // BV6LC Test
import radio.yl3ask.ft8yl.LogExt;

import android.graphics.Color;


import com.google.android.material.card.MaterialCardView;

import android.widget.FrameLayout;
import android.view.Gravity;
import android.widget.LinearLayout;

import android.graphics.Typeface;


import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.Fragment;

import android.widget.PopupWindow;

import android.graphics.drawable.ColorDrawable;

import android.app.Activity;

public class CallingListAdapter extends RecyclerView.Adapter<CallingListAdapter.CallingListItemHolder> {
    public enum ShowMode{CALLING_LIST,MY_CALLING,TRACKER}
    private static final String TAG = "CallingListAdapter";
    
    /** Snapshot shown on screen; the decode thread keeps changing {@link #source}. */
    private  ArrayList<Ft8Message> ft8MessageArrayList;
    private ArrayList<Ft8Message> source;
	private MainViewModel mainViewModel;
    private Context context;

    private final ShowMode showMode;
    private View.OnClickListener onItemClickListener;
    /** Our transmission, shown after the messages while on air and fading out once sent. */
    private Ft8Message transmitRow;

    public void setTransmitRow(Ft8Message row) {
        transmitRow = row;
        notifyDataSetChanged();
    }


	@Override
	public void onViewRecycled(@NonNull CallingListItemHolder holder) {
		super.onViewRecycled(holder);
		holder.callListCardView.setOnClickListener(null);
	}
	
	@Override
    public void onDetachedFromRecyclerView(@NonNull RecyclerView recyclerView) {
        super.onDetachedFromRecyclerView(recyclerView);
        onItemClickListener = null;
        // menuListener is final and cannot be nulled; it is already unbound in onViewRecycled/Release
    }

	private void buildPopupMenu(android.widget.PopupMenu popup, View view) {
		int position = (int) view.getTag();
		if (position == -1) return;
		if (position >= ft8MessageArrayList.size()) return;

		Ft8Message ft8Message = ft8MessageArrayList.get(position);

		// ==== Original button logic below ====

		if (!ft8Message.getCallsignTo().contains("...")
				&& !GeneralVariables.checkIsMyCallsign(ft8Message.getCallsignTo())
				&& !(ft8Message.i3 == 0 && ft8Message.n3 == 0)) {

			if (!ft8Message.checkIsCQ()) {
				if (showMode == ShowMode.CALLING_LIST) {
					popup.getMenu().add(0, 0, 0,
						String.format(GeneralVariables.getStringFromResource(R.string.tracking_receiver),
							ft8Message.getCallsignTo(), ft8Message.toWhere)
					).setActionView(view);
				}

				if (!mainViewModel.ft8TransmitSignal.isSynFrequency()) { // call
					popup.getMenu().add(0, 1, 0,
						String.format(GeneralVariables.getStringFromResource(R.string.calling_receiver),
							ft8Message.getCallsignTo(), ft8Message.toWhere)
					).setActionView(view);
				}

				if (GeneralVariables.checkIsMyCallsign(ft8Message.getCallsignTo())) {
					popup.getMenu().add(0, 4, 0,
						String.format(GeneralVariables.getStringFromResource(R.string.reply_to),
							ft8Message.getCallsignFrom(), ft8Message.fromWhere)
					).setActionView(view);
				}

				if (showMode != ShowMode.TRACKER) {
					popup.getMenu().add(0, 5, 0,
						String.format(GeneralVariables.getStringFromResource(R.string.qsl_qrz_confirmation_s),
							ft8Message.getCallsignTo())
					).setActionView(view);
				}

				popup.getMenu().add(0, 7, 0,
					String.format(GeneralVariables.getStringFromResource(R.string.qsl_query_log_menu),
						ft8Message.getCallsignTo())
				).setActionView(view);
			}
		}

		if (!ft8Message.getCallsignFrom().contains("...")
				&& !GeneralVariables.checkIsMyCallsign(ft8Message.getCallsignFrom())
				&& !(ft8Message.i3 == 0 && ft8Message.n3 == 0)) {

			if (showMode == ShowMode.CALLING_LIST) {
				popup.getMenu().add(1, 2, 0,
					String.format(GeneralVariables.getStringFromResource(R.string.tracking),
						ft8Message.getCallsignFrom(), ft8Message.fromWhere)
				).setActionView(view);
			}

			popup.getMenu().add(1, 3, 0,
				String.format(GeneralVariables.getStringFromResource(R.string.calling),
					ft8Message.getCallsignFrom(), ft8Message.fromWhere)
			).setActionView(view);

			if (showMode != ShowMode.TRACKER) {
				popup.getMenu().add(1, 6, 0,
					String.format(GeneralVariables.getStringFromResource(R.string.qsl_qrz_confirmation_s),
						ft8Message.getCallsignFrom())
				).setActionView(view);
			}

			popup.getMenu().add(0, 8, 0,
				String.format(GeneralVariables.getStringFromResource(R.string.qsl_query_log_menu),
					ft8Message.getCallsignFrom())
			).setActionView(view);
		}
	}

    public CallingListAdapter(Context context, MainViewModel mainViewModel
            , ArrayList<Ft8Message> messages, ShowMode showMode) {
        this.mainViewModel = mainViewModel;
		this.context = context.getApplicationContext(); 
        this.showMode=showMode;
        source = messages;
        ft8MessageArrayList = snapshot(messages);
    }

    // toArray() never throws on concurrent change, but a trim racing it can leave null slots.
    private static ArrayList<Ft8Message> snapshot(ArrayList<Ft8Message> list) {
        if (list == null) return null;
        // Writers of ft8Messages and transmitMessages hold the list's own lock.
        Object[] items;
        synchronized (list) { items = list.toArray(); }
        ArrayList<Ft8Message> copy = new ArrayList<>(items.length);
        for (Object message : items) if (message != null) copy.add((Ft8Message) message);
        return copy;
    }

    /** Use instead of notifyDataSetChanged(): takes a fresh snapshot of the shared list first. */
    public void refresh() {
        ft8MessageArrayList = snapshot(source);
        notifyDataSetChanged();
    }

    /** Shows rows built by the caller (decodes plus early decodes); swipe-delete still edits the source list. */
    public void refresh(ArrayList<Ft8Message> rows) {
        ft8MessageArrayList = snapshot(rows);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public CallingListItemHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        ViewGroup item = (ViewGroup) inflater.inflate(R.layout.call_list_slot_item, parent, false);
        int rowLayout = GeneralVariables.simpleCallItemMode
                ? R.layout.call_list_holder_simple_item : R.layout.call_list_holder_item;
        inflater.inflate(rowLayout, item, true);
        return new CallingListItemHolder(item, onItemClickListener);
    }

    /**
     * Delete a message
     *
     * @param position position in the list
     */
    public void deleteMessage(int position) {
        if (position < 0 || position >= ft8MessageArrayList.size()) {
            return;
        }
        Ft8Message removed = ft8MessageArrayList.remove(position);
        if (source != null) synchronized (source) { source.remove(removed); }
        notifyItemRemoved(position);
        if (position < ft8MessageArrayList.size()) {
            notifyItemChanged(position);
        }
    }

    /** The row a popup was opened on; positions shift when decodes trim the list. */
    private Ft8Message popupMessage;

    /** The message a popup menu item acts on: the long-pressed row, not whatever is at its position now. */
    public Ft8Message getMenuMessage(int position) {
        return popupMessage != null ? popupMessage : getMessageByPosition(position);
    }

    public Ft8Message getMessageByPosition(int position){
        if (ft8MessageArrayList==null) return null;
        if (position<0) return null;
        if (position == ft8MessageArrayList.size() && transmitRow != null) return transmitRow;
        if (position>ft8MessageArrayList.size()-1) return null;
        return ft8MessageArrayList.get(position);
    }

    /**
     * Get the message from the holder
     *
     * @param holder holder
     * @return ft8message
     */
    public Ft8Message getMessageByViewHolder(RecyclerView.ViewHolder holder) {
        return getMessageByPosition(holder.getBindingAdapterPosition());
    }

    /** True if the row at this position opens a new slot (time, mode or band changed). */
    boolean startsSlot(int position) {
        Ft8Message message = getMessageByPosition(position);
        if (message == null) return false;
        Ft8Message previous = getMessageByPosition(position - 1);
        return previous == null || previous.getSlotStartUtc() != message.getSlotStartUtc()
                || previous.signalFormat != message.signalFormat || previous.band != message.band;
    }

    /** The slot header text: UTC start, sequence and dial frequency. */
    static String slotLabel(Context context, Ft8Message message) {
        long slotStart = message.getSlotStartUtc();
        String utc = UtcTimer.getTimeHHMMSS(slotStart);
        String time = utc.substring(0, 2) + ":" + utc.substring(2, 4) + ":" + utc.substring(4);
        if (Math.floorMod(slotStart, 1000) == 500) time += ".5";
        String label = context.getString(R.string.calling_slot_header, time, message.getSequence());
        if (message.band > 0) {
            label = context.getString(R.string.calling_slot_frequency, label,
                    BaseRigOperation.getFrequencyStr(message.band));
        }
        return label;
    }

    @SuppressLint("ResourceAsColor")
    @Override
    public void onBindViewHolder(@NonNull CallingListItemHolder holder, int position) {
		
        Context rowContext = holder.itemView.getContext();
        MaterialCardView cardView = holder.callListCardView;
		
        //holder.callListHolderConstraintLayout.setTag(position);//tag the layout to locate the message
		holder.callListCardView.setTag(position);
		holder.itemView.setTag(position);
		
        holder.ft8Message = getMessageByPosition(position);
        holder.showMode = showMode; // decode list or followed-messages list


        Ft8Message message = holder.ft8Message;
        cardView.setOnClickListener(message.isEarlyDecode ? null : onItemClickListener);
        cardView.setClickable(!message.isEarlyDecode && onItemClickListener != null);
        cardView.setAlpha(message.isEarlyDecode ? 0.8f : 1f);
        boolean startsSlot = startsSlot(position);
        holder.slotHeader.setVisibility(startsSlot ? View.VISIBLE : View.GONE);
        if (startsSlot) holder.slotHeader.setText(slotLabel(rowContext, message));
        holder.isWeakSignalImageView.setVisibility(message.isWeakSignal ? View.VISIBLE : View.INVISIBLE);
        holder.callListDtTextView.setTextColor(rowContext.getColor(R.color.ui_text));

        holder.callingListIdBTextView.setText(holder.ft8Message.getdB());
		
		//if(GeneralVariables.darkModeSetting==1){ //light mode
			// Bold when the time offset is too large
			holder.callListDtTextView.setText(holder.ft8Message.getDt());
			
			if (holder.ft8Message.time_sec > 1.0f || holder.ft8Message.time_sec < -0.05) {
				holder.callListDtTextView.setTypeface(null, Typeface.BOLD);
			}
			else
				holder.callListDtTextView.setTypeface(null, Typeface.NORMAL);
			

		// Call frequency
        holder.callingListFreqTextView.setText(holder.ft8Message.getFreq_hz());
        // Beside the tracker map the list is half the screen wide: dt and audio offset give the message room.
        int numbers = showMode == ShowMode.TRACKER ? View.GONE : View.VISIBLE;
        holder.callListDtTextView.setVisibility(numbers);
        holder.callingListFreqTextView.setVisibility(numbers);
        View messageStart = holder.itemView.findViewById(R.id.guideline2);
        if (messageStart != null) {
            androidx.constraintlayout.widget.ConstraintLayout.LayoutParams params =
                    (androidx.constraintlayout.widget.ConstraintLayout.LayoutParams) messageStart.getLayoutParams();
            int begin = Math.round((showMode == ShowMode.TRACKER ? 48 : 105) * rowContext.getResources().getDisplayMetrics().density);
            if (params.guideBegin != begin) {
                params.guideBegin = begin;
                messageStart.setLayoutParams(params);
            }
        }

        //Check whether the callsign was worked; stored in holder.otherBandIsQso
		// Strike through if worked
        setQueryHolderQSL_Callsign(holder);

        boolean sentByMe = GeneralVariables.checkIsMyCallsign(holder.ft8Message.getCallsignFrom());
        boolean related = sentByMe || GeneralVariables.checkIsMyCallsign(holder.ft8Message.getCallsignTo());
        boolean followed = holder.ft8Message.isFollow_Callsign || holder.ft8Message.isPotaSota;

        int messageColor = R.color.ui_text;
        if (followed) {
            messageColor = R.color.ui_message_followed;
        } else if (holder.ft8Message.checkIsCQ()) {
            messageColor = holder.ft8Message.isQSL_Callsign
                    ? R.color.ui_message_worked : R.color.ui_message_cq;
        } else if (related) {
            messageColor = R.color.ui_message_related;
        }
        holder.callListMessageTextView.setTypeface(null, followed ? Typeface.BOLD : Typeface.NORMAL);
        holder.callListMessageTextView.setTextColor(rowContext.getColor(messageColor));

		//Message text
        holder.callListMessageTextView.setText(holder.ft8Message.getMessageText(true));

        //Compute distance
        holder.callingListDistTextView.setText(MaidenheadGrid.getDistStr(
                GeneralVariables.getMyMaidenheadGrid()
                , holder.ft8Message.getMaidenheadGrid(mainViewModel.databaseOpr)));
				
        holder.callingListCallsignToTextView.setText("");//callee
        holder.callingListCallsignFromTextView.setText("");//caller

        // Message type
        // Standard messages (i3 1 and 2) are nearly every row; only other types are worth a label.
        int i3 = holder.ft8Message.i3;
        holder.callingListCommandIInfoTextView.setText(i3 == 1 || i3 == 2 ? "" : holder.ft8Message.getCommandInfo());

        if (holder.ft8Message.fromWhere != null) {
            setCountry(holder.callingListCallsignFromTextView, holder.ft8Message.fromWhere);
        } else {
            holder.callingListCallsignFromTextView.setText("");
        }

        if (holder.ft8Message.toWhere != null) {
            setCountry(holder.callingListCallsignToTextView, holder.ft8Message.toWhere);
        } else {
            holder.callingListCallsignToTextView.setText("");
        }

        //Mark zones not worked yet
        setFromDxcc(holder);

		// Look up the callsign location and update
		if (!holder.ft8Message.hasCheckedFromLocation && holder.ft8Message.fromWhere == null ) {
			setQueryHolderCallsign(holder); // only if not looked up yet
		}


        //Look up the callsign location; to save CPU, only when from is empty
//            setQueryHolderCallsign(holder);//look up the callsign location

        if (holder.ft8Message.freq_hz <= 0.01f) {//transmit screen
            holder.callingListIdBTextView.setVisibility(View.GONE);
            holder.callListDtTextView.setVisibility(View.GONE);
            holder.callingListFreqTextView.setText("TX");
            holder.callingListDistTextView.setVisibility(View.GONE);
            holder.callingListCommandIInfoTextView.setVisibility(View.GONE);
            holder.callingListCallsignToTextView.setVisibility(View.GONE);
            holder.callingListCallsignFromTextView.setVisibility(View.GONE);
            holder.dxccToImageView.setVisibility(View.GONE);
            holder.ituToImageView.setVisibility(View.GONE);
            holder.cqToImageView.setVisibility(View.GONE);
            holder.dxccFromImageView.setVisibility(View.GONE);
            holder.ituFromImageView.setVisibility(View.GONE);
            holder.cqFromImageView.setVisibility(View.GONE);
        } else if (GeneralVariables.simpleCallItemMode){//compact list mode
            holder.callingListDistTextView.setVisibility(View.GONE);
            holder.callingListCommandIInfoTextView.setVisibility(View.GONE);
            holder.callingListCallsignToTextView.setVisibility(View.GONE);
            holder.dxccToImageView.setVisibility(View.GONE);
            holder.ituToImageView.setVisibility(View.GONE);
            holder.cqToImageView.setVisibility(View.GONE);
        }else {//standard list mode
            holder.callingListIdBTextView.setVisibility(View.VISIBLE);
            holder.callListDtTextView.setVisibility(View.VISIBLE);
            holder.callingListDistTextView.setVisibility(View.VISIBLE);
            holder.callingListCommandIInfoTextView.setVisibility(View.VISIBLE);
            holder.callingListCallsignToTextView.setVisibility(View.VISIBLE);
            holder.callingListCallsignFromTextView.setVisibility(View.VISIBLE);
        }
		
        // Last, so nothing above restyles our transmission.
        if (holder.ft8Message.isTransmitRow) bindTransmitRow(holder);
    }

    /** Sender markers for a new DXCC, CQ zone or ITU zone; they pack inside a fixed-width box so rows align. */
    private void setFromDxcc(@NonNull CallingListItemHolder holder) {

        if (holder.ft8Message.fromDxcc && holder.ft8Message.freq_hz > 0.01f) {
            holder.dxccFromImageView.setVisibility(View.VISIBLE);
        } else {
            holder.dxccFromImageView.setVisibility(View.GONE);
        }

        if (holder.ft8Message.fromCq && holder.ft8Message.freq_hz > 0.01f) {
            holder.cqFromImageView.setVisibility(View.VISIBLE);
        } else {
            holder.cqFromImageView.setVisibility(View.GONE);
        }

        if (holder.ft8Message.fromItu && holder.ft8Message.freq_hz > 0.01f) {
            holder.ituFromImageView.setVisibility(View.VISIBLE);
        } else {
            holder.ituFromImageView.setVisibility(View.GONE);
        }
    }


    //Check whether the callsign was worked; strike through
    private void setQueryHolderQSL_Callsign(@NonNull CallingListItemHolder holder) {
        //Check whether the callsign was worked on this band
		
		// BV6LC: otherwise, after a QSO with someone, every message containing your own callsign gets underlined
		String otherCallsign; // check only the other party

		if (GeneralVariables.checkIsMyCallsign(holder.ft8Message.getCallsignFrom())) {
			// You are the caller; the other party is the callee
			otherCallsign = holder.ft8Message.getCallsignTo();
		} else if (GeneralVariables.checkIsMyCallsign(holder.ft8Message.getCallsignTo())) {
			// You are the callee; the other party is the caller
			otherCallsign = holder.ft8Message.getCallsignFrom();
		} else {
			// Neither is you (third-party QSO); handle or ignore as needed
			otherCallsign = holder.ft8Message.getCallsignFrom();
		}
		//--------------------
		
		//Log.d(TAG, "Worked on this band: " + otherCallsign);
        //if (GeneralVariables.checkQSLCallsign(holder.ft8Message.getCallsignFrom())) {//in the database: strike through
		//if (GeneralVariables.checkQSLCallsign(otherCallsign) && (BaseRigOperation.getMeterFromFreq(GeneralVariables.band)==BaseRigOperation.getMeterFromFreq(holder.ft8Message.band)) ) {//in the database: strike through
		if (GeneralVariables.checkQSLCallsign(otherCallsign)  ) {//in the database: strike through
			//Log.d(TAG, "In the database, strike through" );
            holder.callListMessageTextView.setPaintFlags(
                    holder.callListMessageTextView.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
			holder.ft8Message.isQSL_Callsign=true;
					
        } else {//not in the database: no strike-through
			//Log.d(TAG, "Not in the database, no strike-through" );
            holder.callListMessageTextView.setPaintFlags(
                    holder.callListMessageTextView.getPaintFlags() & (~Paint.STRIKE_THRU_TEXT_FLAG));
        }
        holder.otherBandIsQso = GeneralVariables.checkQSLCallsign_OtherBand(holder.ft8Message.getCallsignFrom());
    }

    /** Style our own transmission: not tappable, accent-coloured text while on air, amber once sent. */
    private void bindTransmitRow(CallingListItemHolder holder) {
        Context rowContext = holder.itemView.getContext();
        int accent = rowContext.getColor(R.color.ui_accent);
        Ft8Message row = holder.ft8Message;
        holder.callListCardView.setOnClickListener(null);
        holder.callListCardView.setClickable(false);
        boolean sent = row.transmitDoneAt != 0;
        holder.callingListIdBTextView.setText("TX");
        holder.callListDtTextView.setText("");
        holder.callListMessageTextView.setTextColor(sent ? rowContext.getColor(R.color.ui_message_related) : accent);
        holder.callListMessageTextView.setPaintFlags(
                holder.callListMessageTextView.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG);
        holder.callingListCommandIInfoTextView.setText("");
        holder.callingListDistTextView.setText(sent ? "Sent" : "Transmitting…");
        if (holder.slotHeader.getVisibility() == View.VISIBLE)
            holder.slotHeader.setText(holder.slotHeader.getText() + ", TX");
    }

    /**
     * Show a country, abbreviating "European"/"Asiatic" to "Eur."/"As." only when the full
     * name does not fit, so the country itself stays readable instead of being cut off.
     */
    private static void setCountry(android.widget.TextView view, String country) {
        view.setText(country);
        if (country == null || !(country.startsWith("European ") || country.startsWith("Asiatic "))) return;
        String shortName = country.startsWith("European ")
                ? "Eur. " + country.substring("European ".length())
                : "As. " + country.substring("Asiatic ".length());
        Runnable fit = () -> {
            int room = view.getWidth() - view.getPaddingLeft() - view.getPaddingRight();
            if (room > 0 && country.contentEquals(view.getText())
                    && view.getPaint().measureText(country) > room) view.setText(shortName);
        };
        if (view.getWidth() > 0) fit.run(); else view.post(fit);
    }

    @Override
    public int getItemCount() {
		return ft8MessageArrayList == null ? 0 : ft8MessageArrayList.size() + (transmitRow != null ? 1 : 0);
    }

    public void setOnItemClickListener(View.OnClickListener onItemClickListener) {
        this.onItemClickListener = onItemClickListener;
    }

    class CallingListItemHolder extends RecyclerView.ViewHolder {
        private static final String TAG = "CallingListItemHolder";
		public MaterialCardView  callListCardView;
		
        ConstraintLayout callListHolderConstraintLayout;
        TextView callingListIdBTextView, callListDtTextView, callingListFreqTextView,
                callListMessageTextView, callingListDistTextView, slotHeader,
                callingListCallsignFromTextView, callingListCallsignToTextView
                , callingListCommandIInfoTextView;
        ImageView dxccToImageView, ituToImageView, cqToImageView, dxccFromImageView
                , ituFromImageView, cqFromImageView,isWeakSignalImageView;
        public Ft8Message ft8Message;
        ShowMode showMode;
        boolean otherBandIsQso = false;


        public CallingListItemHolder(@NonNull View itemView, View.OnClickListener listener
					) {
            super(itemView);
			
			
			callListCardView = itemView.findViewById(R.id.callListCardView);
			callListCardView.setOnClickListener(listener);
			callListCardView.setTag(-1);  // important: used to pass the position

			// Key: let the itemView hand the context menu to the Fragment
			//itemView.setLongClickable(true);  // enable long press

			callListCardView = itemView.findViewById(R.id.callListCardView);
			callListCardView.setLongClickable(true);  // required
			
            callListHolderConstraintLayout = itemView.findViewById(R.id.callListHolderConstraintLayout);
            callingListIdBTextView = itemView.findViewById(R.id.callingListIdBTextView);
            callListDtTextView = itemView.findViewById(R.id.callListDtTextView);
            callingListFreqTextView = itemView.findViewById(R.id.callingListFreqTextView);
            callListMessageTextView = itemView.findViewById(R.id.callListMessageTextView);
            callingListDistTextView = itemView.findViewById(R.id.callingListDistTextView);
            slotHeader = itemView.findViewById(R.id.calling_slot_header);
            callingListCallsignFromTextView = itemView.findViewById(R.id.callingListCallsignFromTextView);
            callingListCallsignToTextView = itemView.findViewById(R.id.callToItemTextView);
            callingListCommandIInfoTextView = itemView.findViewById(R.id.callingListCommandIInfoTextView);

            dxccToImageView = itemView.findViewById(R.id.dxccToImageView);
            ituToImageView = itemView.findViewById(R.id.ituToImageView);
            cqToImageView = itemView.findViewById(R.id.cqToImageView);
            dxccFromImageView = itemView.findViewById(R.id.dxccFromImageView);
            ituFromImageView = itemView.findViewById(R.id.ituFromImageView);
            cqFromImageView = itemView.findViewById(R.id.cqFromImageView);
            isWeakSignalImageView=itemView.findViewById(R.id.isWeakSignalImageView);

            dxccToImageView.setVisibility(View.GONE);
            ituToImageView.setVisibility(View.GONE);
            cqToImageView.setVisibility(View.GONE);
            dxccFromImageView.setVisibility(View.GONE);
            ituFromImageView.setVisibility(View.GONE);
            cqFromImageView.setVisibility(View.GONE);
            callListCardView.setTag(-1);
            callListCardView.setOnClickListener(listener);
			// Use a GestureDetector to detect long press
			

			GestureDetector gestureDetector = new GestureDetector(itemView.getContext(),
				new GestureDetector.SimpleOnGestureListener() {
					
					@Override
					public void onLongPress(MotionEvent e) {
						
						
						int position = getAdapterPosition();
                        Ft8Message row = getMessageByPosition(position);
                        if (row == null || row.isEarlyDecode) return;
                        popupMessage = row;

						View targetView = callListCardView;


						// ensure visual focus
						callListCardView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);

						// Show the PopupMenu on screen
						/*android.widget.PopupMenu popup = new android.widget.PopupMenu(
								itemView.getContext(),
								callListCardView,
								android.view.Gravity.END  // align the menu to the right
						);*/
						showRoundedPopup(callListCardView, position);
						
						targetView.setTag(position);

						// Force show, even if RecyclerView intercepted the touch
						
					}

					@Override
					public boolean onSingleTapUp(MotionEvent e) {
						callListCardView.performClick();
						return super.onSingleTapUp(e);
					}
				});

			callListCardView.setOnTouchListener((v, event) ->
                    ft8Message != null && !ft8Message.isEarlyDecode && gestureDetector.onTouchEvent(event));

        }


    }
	
	
	// BV6LC refresh the view
	// Private Adapter helper
	private void setQueryHolderCallsign(@NonNull CallingListItemHolder holder) {
        final Ft8Message message = holder.ft8Message;
        GeneralVariables.callsignDatabase.getCallsignInformation(message.getCallsignFrom(), callsignInfo ->
                holder.callingListCallsignFromTextView.post(() -> {
                    int position = holder.getAdapterPosition();
                    if (position == RecyclerView.NO_POSITION || ft8MessageArrayList == null
                            || position >= ft8MessageArrayList.size()
                            || holder.ft8Message != message || ft8MessageArrayList.get(position) != message) return;
                    message.fromWhere = callsignInfo.CountryNameEn;
                    message.hasCheckedFromLocation = true;
                    notifyItemChanged(position);
                }));

        GeneralVariables.callsignDatabase.getCallsignInformation(message.getCallsignTo(), callsignInfo ->
                holder.callingListCallsignToTextView.post(() -> {
                    int position = holder.getAdapterPosition();
                    if (position == RecyclerView.NO_POSITION || ft8MessageArrayList == null
                            || position >= ft8MessageArrayList.size()
                            || holder.ft8Message != message || ft8MessageArrayList.get(position) != message) return;
                    message.toWhere = callsignInfo.CountryNameEn;
                    notifyItemChanged(position);
                }));
    }

	// Release
	public void release() {
		this.onItemClickListener = null;
		this.mainViewModel = null;
		this.ft8MessageArrayList = null;
		this.source = null;
		this.context = null;
	}
	// Release
	
	public void setData(ArrayList<Ft8Message> newList) {
		this.source = newList;
		refresh();
	}
	
	
	private void showRoundedPopup(View anchor, int position) {
		Context ctx = anchor.getContext();

		// Inflate custom layout
		View popupView = LayoutInflater.from(ctx)
				.inflate(R.layout.popup_menu_round, null);

		LinearLayout menuContainer = popupView.findViewById(R.id.menuContainer);

		// Create the PopupWindow
		PopupWindow popupWindow = new PopupWindow(
				popupView,
				LinearLayout.LayoutParams.WRAP_CONTENT,
				LinearLayout.LayoutParams.WRAP_CONTENT,
				true
		);

        popupWindow.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popupWindow.setOutsideTouchable(true);
        popupWindow.setElevation(dpToPx(4));

		// === Add each menu item dynamically ===
		android.widget.PopupMenu dummy = new android.widget.PopupMenu(ctx, anchor);
		buildPopupMenu(dummy, anchor);   // reuse the existing menu builder

		for (int i = 0; i < dummy.getMenu().size(); i++) {
			android.view.MenuItem item = dummy.getMenu().getItem(i);

			TextView tv = new TextView(ctx);
			tv.setText(item.getTitle());
			tv.setTextSize(16);
			tv.setPadding(dpToPx(12), dpToPx(8), dpToPx(12), dpToPx(8));
			tv.setMinHeight(dpToPx(48));
			tv.setGravity(android.view.Gravity.CENTER_VERTICAL);
			tv.setTextColor(ctx.getColor(R.color.ui_text));
			tv.setBackgroundResource(android.R.drawable.list_selector_background);


			tv.setOnClickListener(v -> {
				// Delegate to the fragment's context menu handler
				FragmentActivity act = (FragmentActivity) ctx;

				for (Fragment parent : act.getSupportFragmentManager().getFragments()) {
					for (Fragment child : parent.getChildFragmentManager().getFragments()) {
						if (child.isVisible()) {
							child.onContextItemSelected(item);
						}
					}
				}

				popupWindow.dismiss();
			});

			menuContainer.addView(tv);
		}

		// === Popup position: right-aligned ===
		
		// === Adjust the PopupWindow position so it stays on screen ===

		// Get screen size
		android.graphics.Rect screenRect = new android.graphics.Rect();
		anchor.getWindowVisibleDisplayFrame(screenRect);

		int screenHeight = screenRect.height();

		// Get the anchor position
		int[] anchorLocation = new int[2];
		anchor.getLocationOnScreen(anchorLocation);

		int anchorY = anchorLocation[1];                 // anchor Y
		int anchorBottom = anchorY + anchor.getHeight(); // anchor bottom

		// Measure the popup height up front
		popupView.measure(
				View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
				View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
		);
		int popupHeight = popupView.getMeasuredHeight();

		int spaceBelow = screenHeight - anchorBottom; // space below the anchor
		int spaceAbove = anchorY;                    // space above the anchor

		if (spaceBelow >= popupHeight) {
			// Enough space below -> show below the anchor
			popupWindow.showAsDropDown(anchor, 20, 0);
		} else if (spaceAbove >= popupHeight) {
			// Enough space above -> show above the anchor
			popupWindow.showAsDropDown(anchor, 20, -(anchor.getHeight() + popupHeight));
		} else {
			// Neither -> center on screen to avoid clipping
			popupWindow.showAtLocation(anchor, Gravity.CENTER, 20, 0);
		}

	}


	private int dpToPx(int dp) {
		float density = this.context.getResources().getDisplayMetrics().density;
		return Math.round((float) dp * density);
	}

	
}